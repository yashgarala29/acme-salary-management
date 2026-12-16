package com.acme.salary.authentication.web;

import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;

import com.acme.salary.authentication.application.AuthenticationService;
import com.acme.salary.authentication.security.InMemoryTokenRevocationStore;
import com.acme.salary.configuration.security.JwtProperties;
import com.acme.salary.shared.web.ApiExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.security.authentication.AuthenticationManager;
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
        });
        assertThat(transientMvc.post().uri("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"hr1\",\"password\":\"Abc@123\"}"))
                .hasStatus(503)
                .bodyJson()
                .extractingPath("$.code").isEqualTo("SERVICE_UNAVAILABLE");

        MockMvcTester internalMvc = mockMvc(auth -> {
            throw new InternalAuthenticationServiceException(
                    "db broken", new DataAccessResourceFailureException("corrupt schema"));
        });
        assertThat(internalMvc.post().uri("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"hr1\",\"password\":\"Abc@123\"}"))
                .hasStatus(500)
                .bodyJson()
                .extractingPath("$.code").isEqualTo("INTERNAL_ERROR");
    }

    private static MockMvcTester mockMvc(AuthenticationManager authManager) {
        var authService = new AuthenticationService(
                authManager,
                (subject, scopes) -> null,
                new InMemoryTokenRevocationStore(Clock.systemUTC()),
                new JwtProperties("acme-salary", Duration.ofMinutes(15), "hr"));
        return MockMvcTester.create(MockMvcBuilders
                .standaloneSetup(new AuthController(authService))
                .setControllerAdvice(new ApiExceptionHandler())
                .build());
    }
}
