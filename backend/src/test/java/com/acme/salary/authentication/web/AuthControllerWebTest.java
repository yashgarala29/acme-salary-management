package com.acme.salary.authentication.web;

import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;

import com.acme.salary.authentication.application.AuthenticationService;
import com.acme.salary.authentication.application.LoginAttemptLimiter;
import com.acme.salary.authentication.security.InMemoryTokenRevocationStore;
import com.acme.salary.configuration.security.JwtProperties;
import com.acme.salary.configuration.security.LoginThrottleProperties;
import com.acme.salary.shared.web.ApiExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.assertj.core.api.Assertions.assertThat;

class AuthControllerWebTest {

    @Test
    void mapsTransientBackendFaultToSanitized503AndNonTransientFaultToSanitized500() {
        MockMvcTester transientMvc = mockMvc(auth -> {
            throw new InternalAuthenticationServiceException(
                    "sqlite busy", new CannotGetJdbcConnectionException(
                            "busy", new SQLException("database is locked", null, 5)));
        }, LoginThrottleProperties.defaults());
        assertThat(transientMvc.post().uri("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"hr1\",\"password\":\"Abc@123\"}"))
                .hasStatus(503)
                .bodyJson()
                .extractingPath("$.code").isEqualTo("SERVICE_UNAVAILABLE");

        MockMvcTester internalMvc = mockMvc(auth -> {
            throw new InternalAuthenticationServiceException(
                    "db broken", new DataAccessResourceFailureException("corrupt schema"));
        }, LoginThrottleProperties.defaults());
        assertThat(internalMvc.post().uri("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"hr1\",\"password\":\"Abc@123\"}"))
                .hasStatus(500)
                .bodyJson()
                .extractingPath("$.code").isEqualTo("INTERNAL_ERROR");
    }

    @Test
    void returns429WithRetryAfterHeaderWhenLoginIsThrottled() {
        var props = new LoginThrottleProperties(true, 2, Duration.ofSeconds(60), Duration.ofSeconds(60), 10, 10, 100);
        MockMvcTester mvc = mockMvc(auth -> {
            throw new BadCredentialsException("bad");
        }, props);

        for (int i = 0; i < 2; i++) {
            assertThat(mvc.post().uri("/api/v1/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"username\":\"hr1\",\"password\":\"wrong\"}"))
                    .hasStatus(401);
        }

        var throttled = mvc.post().uri("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"hr1\",\"password\":\"wrong\"}");
        assertThat(throttled)
                .hasStatus(429)
                .headers().hasValue("Retry-After", "60")
                .hasValue("Cache-Control", "no-store");
        assertThat(throttled)
                .bodyJson()
                .extractingPath("$.code").isEqualTo("TOO_MANY_REQUESTS");
    }

    private static MockMvcTester mockMvc(AuthenticationManager authManager, LoginThrottleProperties throttleProps) {
        var authService = new AuthenticationService(
                authManager,
                (subject, scopes) -> null,
                new InMemoryTokenRevocationStore(Clock.systemUTC()),
                new JwtProperties("acme-salary", Duration.ofMinutes(15), "hr"),
                new LoginAttemptLimiter(Clock.systemUTC(), throttleProps));
        return MockMvcTester.create(MockMvcBuilders
                .standaloneSetup(new AuthController(authService))
                .setControllerAdvice(new ApiExceptionHandler())
                .build());
    }
}
