package com.acme.salary;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import com.acme.salary.configuration.security.JwtProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.json.JsonParserFactory;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("demo")
@DirtiesContext
@ExtendWith(OutputCaptureExtension.class)
class SalaryManagementApplicationTest {

    private static final String TEST_PASSWORD = "Abc@123";

    @TempDir
    static Path databaseDirectory;

    @DynamicPropertySource
    static void configureDatabase(DynamicPropertyRegistry registry) {
        registry.add("ACME_DB_PATH", () -> databaseDirectory.resolve("test.db").toString());
    }

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JwtEncoder jwtEncoder;

    @Autowired
    private JwtProperties jwtProperties;

    @LocalServerPort
    private int port;

    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void initializesSQLiteAndEnablesForeignKeys() {
        assertThat(databaseDirectory.resolve("test.db")).exists();
        assertThat(jdbc.queryForObject("PRAGMA foreign_keys", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("PRAGMA journal_mode", String.class)).isEqualTo("wal");
        assertThat(jdbc.queryForList("SELECT username FROM app_user ORDER BY username", String.class))
                .containsExactly("hr1", "hr2", "hr3");
        String passwordHash = jdbc.queryForObject(
                "SELECT password_hash FROM app_user WHERE username = ?", String.class, "HR2");
        assertThat(new BCryptPasswordEncoder().matches(TEST_PASSWORD, passwordHash)).isTrue();
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO app_user (username, password_hash) VALUES (?, ?)", "HR2", passwordHash))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("SQLITE_CONSTRAINT_UNIQUE");
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO app_user (username, password_hash) VALUES (?, ?)", "invalid name", passwordHash))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("SQLITE_CONSTRAINT_CHECK");
    }

    @Test
    void servesHealthAndRejectsAnonymousApiCalls() throws Exception {
        assertThat(send(request("/actuator/health").GET()).statusCode()).isEqualTo(200);
        var session = send(request("/api/v1/session").GET());
        assertThat(session.statusCode()).isEqualTo(401);
        assertThat(JsonParserFactory.getJsonParser().parseMap(session.body()))
                .containsEntry("code", "UNAUTHENTICATED");
        assertThat(send(request("/api/v1/auth/logout").POST(HttpRequest.BodyPublishers.noBody())).statusCode())
                .isEqualTo(401);
    }

    @Test
    void rejectsWrongPasswordUnknownAccountAndMissingCredentials() throws Exception {
        var missing = login("  ", "");
        assertThat(missing.statusCode()).isEqualTo(400);
        assertThat(JsonParserFactory.getJsonParser().parseMap(missing.body()))
                .containsEntry("code", "VALIDATION");

        var wrongPassword = login("hr1", "incorrect-password");
        assertThat(wrongPassword.statusCode()).isEqualTo(401);
        assertThat(JsonParserFactory.getJsonParser().parseMap(wrongPassword.body()))
                .containsEntry("code", "UNAUTHENTICATED");

        assertThat(login("unknown-account", TEST_PASSWORD).statusCode()).isEqualTo(401);
    }

    @ParameterizedTest
    @ValueSource(strings = {"HR1", "hr2", "hr3"})
    void signsInWithoutCookiesAndUsesBearerToken(String username) throws Exception {
        var login = login(username, TEST_PASSWORD);
        assertThat(login.statusCode()).isEqualTo(200);
        assertThat(login.headers().firstValue("Set-Cookie")).isEmpty();
        assertThat(login.headers().firstValue("Cache-Control")).hasValue("no-store");
        var body = JsonParserFactory.getJsonParser().parseMap(login.body());
        assertThat(body).containsEntry("tokenType", "Bearer");
        String token = (String) body.get("accessToken");
        assertThat(token).isNotBlank();

        var session = send(request("/api/v1/session").header("Authorization", "Bearer " + token).GET());
        assertThat(session.statusCode()).isEqualTo(200);
        assertThat(session.headers().firstValue("Set-Cookie")).isEmpty();
        assertThat(JsonParserFactory.getJsonParser().parseMap(session.body()))
                .containsEntry("actor", username.toLowerCase(java.util.Locale.ROOT));

        var invalid = send(request("/api/v1/session").header("Authorization", "Bearer " + token + ".invalid").GET());
        assertThat(invalid.statusCode()).isEqualTo(401);
    }

    @Test
    void logoutRejectsEveryCopyOfThatTokenAndPreservesOtherLogins() throws Exception {
        String first = accessToken();
        String second = accessToken();

        var logout = send(request("/api/v1/auth/logout").header("Authorization", "Bearer " + first)
                .POST(HttpRequest.BodyPublishers.noBody()));
        assertThat(logout.statusCode()).isEqualTo(204);
        assertThat(logout.headers().firstValue("Set-Cookie")).isEmpty();
        assertThat(logout.headers().firstValue("Cache-Control")).hasValue("no-store");

        assertThat(send(request("/api/v1/session").header("Authorization", "Bearer " + first).GET())
                .statusCode()).isEqualTo(401);
        assertThat(send(request("/api/v1/auth/logout").header("Authorization", "Bearer " + first)
                .POST(HttpRequest.BodyPublishers.noBody())).statusCode()).isEqualTo(401);
        assertThat(send(request("/api/v1/auth/logout").header("Authorization", "Bearer " + first + ".invalid")
                .POST(HttpRequest.BodyPublishers.noBody())).statusCode()).isEqualTo(401);

        assertThat(send(request("/api/v1/session").header("Authorization", "Bearer " + second).GET())
                .statusCode()).isEqualTo(200);
    }

    @Test
    void rejectsExpiredTokensAndTokensWithoutHrScope() throws Exception {
        Instant now = Instant.now();
        String expiredToken = encodeToken("hr", now.minusSeconds(120), now.minusSeconds(10));
        String wrongScopeToken = encodeToken("viewer", now, now.plusSeconds(300));

        assertThat(send(request("/api/v1/session").header("Authorization", "Bearer " + expiredToken).GET())
                .statusCode()).isEqualTo(401);
        assertThat(send(request("/api/v1/auth/logout").header("Authorization", "Bearer " + expiredToken)
                .POST(HttpRequest.BodyPublishers.noBody())).statusCode()).isEqualTo(401);

        var wrongScopeSession = send(request("/api/v1/session").header("Authorization", "Bearer " + wrongScopeToken).GET());
        assertThat(wrongScopeSession.statusCode()).isEqualTo(403);
        assertThat(JsonParserFactory.getJsonParser().parseMap(wrongScopeSession.body()))
                .containsEntry("code", "FORBIDDEN");
        assertThat(send(request("/api/v1/auth/logout").header("Authorization", "Bearer " + wrongScopeToken)
                .POST(HttpRequest.BodyPublishers.noBody())).statusCode()).isEqualTo(403);
    }

    @Test
    void logsAuthLifecycleWithoutExposingCredentialsOrTokens(CapturedOutput output) throws Exception {
        String token = accessToken();
        assertThat(send(request("/api/v1/auth/logout").header("Authorization", "Bearer " + token)
                .POST(HttpRequest.BodyPublishers.noBody())).statusCode()).isEqualTo(204);

        assertThat(output)
                .contains("HR login succeeded for actor=hr1")
                .contains("HR logout succeeded for actor=hr1")
                .doesNotContain(TEST_PASSWORD)
                .doesNotContain(token);
    }

    private String encodeToken(String scope, Instant issuedAt, Instant expiresAt) {
        var claims = JwtClaimsSet.builder()
                .issuer(jwtProperties.issuer())
                .id(UUID.randomUUID().toString())
                .subject("hr1")
                .issuedAt(issuedAt)
                .expiresAt(expiresAt)
                .claim("scope", scope)
                .build();
        var header = JwsHeader.with(MacAlgorithm.HS256).build();
        return jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    private String accessToken() throws Exception {
        var response = login("hr1", TEST_PASSWORD);
        assertThat(response.statusCode()).isEqualTo(200);
        return (String) JsonParserFactory.getJsonParser().parseMap(response.body()).get("accessToken");
    }

    private HttpResponse<String> login(String username, String password) throws Exception {
        String json = """
                {"username":"%s","password":"%s"}
                """.formatted(username, password);
        return send(request("/api/v1/auth/login")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json)));
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(5));
    }

    private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
