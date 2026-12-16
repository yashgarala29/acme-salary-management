package com.acme.salary.authentication;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import com.acme.salary.SalaryManagementApplication;
import com.acme.salary.configuration.security.JwtProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.json.JsonParserFactory;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.MAP;

class AuthenticationErrorHandlingIntegrationTest {

    private final HttpClient http = HttpClient.newHttpClient();
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);

    @Test
    void validatesLoginInputsAndPreservesMultibyteAndWhitespacePasswords(@TempDir Path dir) throws Exception {
        Path db = dir.resolve("auth-validation.db");
        String multibyteSecret = "あ".repeat(24);
        String paddedSecret = "  spaced secret!  ";

        try (var context = startWebApp(db, "--spring.profiles.active=demo")) {
            int port = portOf(context);
            var jdbc = context.getBean(org.springframework.jdbc.core.JdbcTemplate.class);
            jdbc.update("INSERT INTO app_user (username, password_hash) VALUES (?, ?)",
                    "multibyte.user", encoder.encode(multibyteSecret));
            jdbc.update("INSERT INTO app_user (username, password_hash) VALUES (?, ?)",
                    "spaced.user", encoder.encode(paddedSecret));

            assertThat(loginRaw(port, "{\"username\":\"\",\"password\":\"abc\"}").statusCode()).isEqualTo(400);
            assertThat(loginRaw(port, "{\"username\":\"   \",\"password\":\"abc\"}").statusCode()).isEqualTo(400);
            assertThat(loginRaw(port, "{\"password\":\"abc\"}").statusCode()).isEqualTo(400);
            assertThat(loginRaw(port, "{\"username\":\"hr1\"}").statusCode()).isEqualTo(400);
            assertThat(loginRaw(port, "{\"username\":\"hr1\",\"password\":\"\"}").statusCode()).isEqualTo(400);

            String oversizedUsername = "u".repeat(65);
            var badUserLength = login(port, oversizedUsername, "Abc@123");
            assertThat(badUserLength.statusCode()).isEqualTo(400);
            assertThat(body(badUserLength)).containsEntry("code", "VALIDATION");
            assertThat(body(badUserLength).get("fieldErrors")).asInstanceOf(MAP).containsKey("username");

            String oversizedMultibytePassword = "あ".repeat(25);
            var badPassBytes = login(port, "multibyte.user", oversizedMultibytePassword);
            assertThat(badPassBytes.statusCode()).isEqualTo(400);
            assertThat(body(badPassBytes)).containsEntry("code", "VALIDATION");
            assertThat(body(badPassBytes).get("fieldErrors")).asInstanceOf(MAP).containsKey("password");

            var malformedJson = loginRaw(port, "{not-valid-json");
            assertThat(malformedJson.statusCode()).isEqualTo(400);
            assertThat(body(malformedJson)).containsEntry("code", "VALIDATION");

            var nullJson = loginRaw(port, "null");
            assertThat(nullJson.statusCode()).isEqualTo(400);
            assertThat(body(nullJson)).containsEntry("code", "VALIDATION");

            var unsupportedType = send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/auth/login"))
                    .timeout(Duration.ofSeconds(5))
                    .header("Content-Type", "text/plain")
                    .POST(HttpRequest.BodyPublishers.ofString("username=hr1"))
                    .build());
            assertThat(unsupportedType.statusCode()).isEqualTo(415);
            assertThat(body(unsupportedType)).containsEntry("code", "REQUEST_ERROR");

            assertThat(login(port, "multibyte.user", multibyteSecret).statusCode()).isEqualTo(200);
            assertThat(login(port, "spaced.user", paddedSecret).statusCode()).isEqualTo(200);
            assertThat(login(port, "spaced.user", paddedSecret.trim()).statusCode()).isEqualTo(401);
        }
    }

    @Test
    void returnsIdenticalGeneric401ForWrongPasswordAndUnknownUserAndSanitizes500And503(@TempDir Path dir) throws Exception {
        Path db = dir.resolve("auth-classification.db");
        try (var context = startWebApp(db, "--spring.profiles.active=demo")) {
            int port = portOf(context);

            var wrongPass = login(port, "hr1", "wrong-password");
            var unknownUser = login(port, "nobody.here", "Abc@123");
            assertThat(wrongPass.statusCode()).isEqualTo(401);
            assertThat(unknownUser.statusCode()).isEqualTo(401);
            assertThat(body(wrongPass)).isEqualTo(body(unknownUser));
            assertThat(body(wrongPass)).containsEntry("code", "UNAUTHENTICATED");

            var jwtEncoder = context.getBean(JwtEncoder.class);
            var jwtProps = context.getBean(JwtProperties.class);
            String hrToken = encodeToken(jwtEncoder, jwtProps.issuer(), jwtProps.requiredScope(),
                    Instant.now(), Instant.now().plusSeconds(300));
            var methodNotAllowed = send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/auth/login"))
                    .timeout(Duration.ofSeconds(5))
                    .header("Authorization", "Bearer " + hrToken)
                    .GET()
                    .build());
            assertThat(methodNotAllowed.statusCode()).isEqualTo(405);

            var jdbc = context.getBean(org.springframework.jdbc.core.JdbcTemplate.class);
            jdbc.execute("ALTER TABLE app_user RENAME TO app_user_broken");
            try {
                var backendFailure = login(port, "hr1", "Abc@123");
                assertThat(backendFailure.statusCode()).isEqualTo(500);
                assertThat(body(backendFailure)).containsEntry("code", "INTERNAL_ERROR");
                assertThat(backendFailure.body()).doesNotContain("app_user_broken", "SQL", "Exception", "Abc@123");
            } finally {
                jdbc.execute("ALTER TABLE app_user_broken RENAME TO app_user");
            }
        }
    }

    @Test
    void enforcesNormalizedCustomJwtScopeAcrossIssuanceAndAuthorizationAndRejectsBadTokens(@TempDir Path dir) throws Exception {
        Path db = dir.resolve("custom-scope.db");

        try (var context = startWebApp(
                db,
                "--spring.profiles.active=demo",
                "--acme.security.jwt.required-scope=  hr-custom  ")) {
            int port = portOf(context);

            var loginResp = login(port, "hr1", "Abc@123");
            assertThat(loginResp.statusCode()).isEqualTo(200);
            String customScopeToken = (String) body(loginResp).get("accessToken");

            var sessionOk = send(bearerGet(port, "/api/v1/session", customScopeToken));
            assertThat(sessionOk.statusCode()).isEqualTo(200);

            var jwtEncoder = context.getBean(JwtEncoder.class);
            var jwtProps = context.getBean(JwtProperties.class);
            assertThat(jwtProps.requiredScope()).isEqualTo("hr-custom");

            String wrongScopeToken = encodeToken(jwtEncoder, jwtProps.issuer(), "hr",
                    Instant.now(), Instant.now().plusSeconds(300));
            assertThat(send(bearerGet(port, "/api/v1/session", wrongScopeToken)).statusCode()).isEqualTo(403);

            String expiredToken = encodeToken(jwtEncoder, jwtProps.issuer(), "hr-custom",
                    Instant.now().minusSeconds(120), Instant.now().minusSeconds(10));
            assertThat(send(bearerGet(port, "/api/v1/session", expiredToken)).statusCode()).isEqualTo(401);

            var logout = send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/auth/logout"))
                    .timeout(Duration.ofSeconds(5))
                    .header("Authorization", "Bearer " + customScopeToken)
                    .POST(HttpRequest.BodyPublishers.noBody())
                    .build());
            assertThat(logout.statusCode()).isEqualTo(204);
            assertThat(send(bearerGet(port, "/api/v1/session", customScopeToken)).statusCode()).isEqualTo(401);
        }
    }

    @Test
    void normalizesBlankConfiguredScopeToDefaultHrAcrossEndpoints(@TempDir Path dir) throws Exception {
        Path db = dir.resolve("blank-scope.db");

        try (var context = startWebApp(
                db,
                "--spring.profiles.active=demo",
                "--acme.security.jwt.required-scope=   ")) {
            int port = portOf(context);
            assertThat(context.getBean(JwtProperties.class).requiredScope()).isEqualTo("hr");

            var loginResp = login(port, "hr1", "Abc@123");
            assertThat(loginResp.statusCode()).isEqualTo(200);
            String token = (String) body(loginResp).get("accessToken");
            assertThat(send(bearerGet(port, "/api/v1/catalogs", token)).statusCode()).isEqualTo(200);
        }
    }

    private static ConfigurableApplicationContext startWebApp(Path db, String... extraArgs) {
        String[] baseArgs = {
                "--server.port=0",
                "--acme.seed.on-startup=false",
                "--ACME_DB_PATH=" + db.toString().replace('\\', '/')
        };
        String[] allArgs = new String[baseArgs.length + extraArgs.length];
        System.arraycopy(baseArgs, 0, allArgs, 0, baseArgs.length);
        System.arraycopy(extraArgs, 0, allArgs, baseArgs.length, extraArgs.length);
        return SpringApplication.run(SalaryManagementApplication.class, allArgs);
    }

    private static int portOf(ConfigurableApplicationContext context) {
        return ((WebServerApplicationContext) context).getWebServer().getPort();
    }

    private HttpResponse<String> login(int port, String username, String password) throws Exception {
        return loginRaw(port, "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}");
    }

    private HttpResponse<String> loginRaw(int port, String rawJson) throws Exception {
        return send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/auth/login"))
                .timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(rawJson))
                .build());
    }

    private static HttpRequest bearerGet(int port, String path, String token) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(5))
                .header("Authorization", "Bearer " + token)
                .GET()
                .build();
    }

    private HttpResponse<String> send(HttpRequest request) throws Exception {
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static Map<String, Object> body(HttpResponse<String> response) {
        return JsonParserFactory.getJsonParser().parseMap(response.body());
    }

    private static String encodeToken(
            JwtEncoder encoder,
            String issuer,
            String scope,
            Instant issuedAt,
            Instant expiresAt) {
        var claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .id(UUID.randomUUID().toString())
                .subject("hr1")
                .issuedAt(issuedAt)
                .expiresAt(expiresAt)
                .claim("scope", scope)
                .build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }
}
