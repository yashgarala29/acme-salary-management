package com.acme.salary.authentication;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import com.acme.salary.SalaryManagementApplication;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.json.JsonParserFactory;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(
        classes = SalaryManagementApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "acme.security.login-throttle.enabled=true",
                "acme.security.login-throttle.max-attempts=3",
                "acme.security.login-throttle.window=60s",
                "acme.security.login-throttle.lock-duration=60s",
                "acme.security.login-throttle.client-max-attempts=50",
                "acme.security.login-throttle.account-max-attempts=20"
        })
@ActiveProfiles("demo")
@Import(LoginThrottlingIntegrationTest.ControllableClockConfig.class)
@DirtiesContext
class LoginThrottlingIntegrationTest {

    @TempDir
    static Path databaseDirectory;

    @DynamicPropertySource
    static void configureDatabase(DynamicPropertyRegistry registry) {
        registry.add("ACME_DB_PATH", () -> databaseDirectory.resolve("throttling-test.db").toString());
    }

    @LocalServerPort
    private int port;

    @Autowired
    private AdjustableClock adjustableClock;

    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void enforcesThresholdRetryAfterHeadersUntrustedForwardingAndClockRecovery() throws Exception {
        // Validation errors do not trip throttling
        for (int i = 0; i < 4; i++) {
            assertThat(login("hr1", "").statusCode()).isEqualTo(400);
        }

        // 3 failed logins return identical generic 401
        for (int i = 0; i < 3; i++) {
            var bad = login("hr1", "wrong-pass");
            assertThat(bad.statusCode()).isEqualTo(401);
            assertThat(body(bad)).containsEntry("code", "UNAUTHENTICATED");
        }

        // 4th request (even with valid password and spoofed X-Forwarded-For) is rejected with 429 + Retry-After
        var throttled = loginWithForwardHeader("hr1", "Abc@123", "203.0.113.99");
        assertThat(throttled.statusCode()).isEqualTo(429);
        assertThat(throttled.headers().firstValue("Retry-After")).hasValue("60");
        assertThat(throttled.headers().firstValue("Cache-Control")).hasValue("no-store");
        assertThat(body(throttled))
                .containsEntry("code", "TOO_MANY_REQUESTS")
                .containsEntry("message", "Too many login attempts. Please try again later.")
                .containsEntry("fieldErrors", Map.of());
        assertThat(throttled.body()).doesNotContain("hr1", "Abc@123");

        // Another user from the same client address stays unaffected
        var independentUser = login("hr2", "Abc@123");
        assertThat(independentUser.statusCode()).isEqualTo(200);

        // Unknown account shows identical 401 -> 429 behavior without leaking existence
        for (int i = 0; i < 3; i++) {
            assertThat(login("ghost.user", "wrong-pass").statusCode()).isEqualTo(401);
        }
        var unknownThrottled = login("ghost.user", "wrong-pass");
        assertThat(unknownThrottled.statusCode()).isEqualTo(429);
        assertThat(unknownThrottled.headers().firstValue("Retry-After")).hasValue("60");
        assertThat(body(unknownThrottled)).isEqualTo(body(throttled));

        // Advance clock 60 seconds -> hr1 immediately recovers without sleeping
        adjustableClock.advance(Duration.ofSeconds(60));
        var recovered = login("hr1", "Abc@123");
        assertThat(recovered.statusCode()).isEqualTo(200);
        String token = (String) body(recovered).get("accessToken");
        var employees = send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/employees"))
                .timeout(Duration.ofSeconds(5))
                .header("Authorization", "Bearer " + token)
                .GET()
                .build());
        assertThat(employees.statusCode()).isEqualTo(200);
    }

    private HttpResponse<String> login(String username, String password) throws Exception {
        String payload = "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}";
        return send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/auth/login"))
                .timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload))
                .build());
    }

    private HttpResponse<String> loginWithForwardHeader(String username, String password, String forwardedFor)
            throws Exception {
        String payload = "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}";
        return send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/auth/login"))
                .timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/json")
                .header("X-Forwarded-For", forwardedFor)
                .POST(HttpRequest.BodyPublishers.ofString(payload))
                .build());
    }

    private HttpResponse<String> send(HttpRequest request) throws Exception {
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static Map<String, Object> body(HttpResponse<String> response) {
        return JsonParserFactory.getJsonParser().parseMap(response.body());
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class ControllableClockConfig {

        @Bean
        @Primary
        AdjustableClock testClock() {
            return new AdjustableClock(Instant.parse("2026-06-01T12:00:00Z"));
        }
    }

    static final class AdjustableClock extends Clock {

        private final AtomicReference<Instant> now;

        AdjustableClock(Instant initial) {
            this.now = new AtomicReference<>(initial);
        }

        void advance(Duration delta) {
            now.updateAndGet(current -> current.plus(delta));
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now.get();
        }
    }
}
