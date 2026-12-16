package com.acme.salary.authentication.application;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import com.acme.salary.configuration.security.JwtProperties;
import com.acme.salary.configuration.security.LoginThrottleProperties;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.security.authentication.ProviderNotFoundException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuthenticationServiceTest {

    private static final JwtProperties DEFAULT_JWT_PROPERTIES =
            new JwtProperties("acme-salary", Duration.ofMinutes(15), "hr");

    @Test
    void rejectsMissingBlankAndMalformedUsernamesAndEmptyOrNullPasswords() {
        var service = service(authentication -> authentication);

        assertThatThrownBy(() -> service.login("  ", ""))
                .isInstanceOf(LoginValidationException.class)
                .satisfies(ex -> assertThat(((LoginValidationException) ex).fieldErrors())
                        .containsKeys("username", "password"));

        assertThatThrownBy(() -> service.login(null, null))
                .isInstanceOf(LoginValidationException.class)
                .satisfies(ex -> assertThat(((LoginValidationException) ex).fieldErrors())
                        .containsKeys("username", "password"));

        assertThatThrownBy(() -> service.login("bad user", "Abc@123"))
                .isInstanceOf(LoginValidationException.class)
                .satisfies(ex -> assertThat(((LoginValidationException) ex).fieldErrors())
                        .containsOnlyKeys("username"));

        assertThatThrownBy(() -> service.login("u".repeat(65), "Abc@123"))
                .isInstanceOf(LoginValidationException.class)
                .satisfies(ex -> assertThat(((LoginValidationException) ex).fieldErrors())
                        .containsOnlyKeys("username"));

        assertThatThrownBy(() -> service.login("hr1", "pass\0word"))
                .isInstanceOf(LoginValidationException.class)
                .satisfies(ex -> assertThat(((LoginValidationException) ex).fieldErrors())
                        .containsOnlyKeys("password"));
    }

    @Test
    void enforcesUtf8ByteLimitCompatibleWithBcryptWithoutTruncatingOrTrimmingPasswords() {
        var seenPassword = new AtomicReference<String>();
        var encoder = new BCryptPasswordEncoder(4);
        var service = service(auth -> {
            seenPassword.set((String) auth.getCredentials());
            return UsernamePasswordAuthenticationToken.authenticated(auth.getName(), null, Set.of());
        });

        String seventyTwoBytesMultibyte = "あ".repeat(24);
        assertThat(seventyTwoBytesMultibyte.getBytes(StandardCharsets.UTF_8)).hasSize(72);
        String bcryptHash = encoder.encode(seventyTwoBytesMultibyte);
        assertThat(encoder.matches(seventyTwoBytesMultibyte, bcryptHash)).isTrue();

        service.login("hr1", seventyTwoBytesMultibyte);
        assertThat(seenPassword.get()).isEqualTo(seventyTwoBytesMultibyte);

        String paddedPassword = "  secret pass  ";
        service.login("hr1", paddedPassword);
        assertThat(seenPassword.get()).isEqualTo(paddedPassword);

        String seventyFiveBytesMultibyte = "あ".repeat(25);
        assertThatThrownBy(() -> service.login("hr1", seventyFiveBytesMultibyte))
                .isInstanceOf(LoginValidationException.class)
                .satisfies(ex -> assertThat(((LoginValidationException) ex).fieldErrors())
                        .containsOnlyKeys("password"));

        String seventyThreeAscii = "a".repeat(73);
        assertThatThrownBy(() -> service.login("hr1", seventyThreeAscii))
                .isInstanceOf(LoginValidationException.class)
                .satisfies(ex -> assertThat(((LoginValidationException) ex).fieldErrors())
                        .containsOnlyKeys("password"));
    }

    @Test
    void mapsCredentialAndAccountRejectionsToIdenticalInvalidCredentialsException() {
        for (RuntimeException rejection : new RuntimeException[]{
                new BadCredentialsException("bad"),
                new UsernameNotFoundException("missing"),
                new DisabledException("disabled")
        }) {
            var service = service(auth -> {
                throw rejection;
            });

            assertThatThrownBy(() -> service.login("hr1", "wrong"))
                    .isInstanceOf(InvalidCredentialsException.class)
                    .hasMessage("Invalid username or password");
        }
    }

    @Test
    void classifiesBackendAndProviderFailuresAsInfrastructureExceptionsInsteadOf401() {
        var dbDown = service(auth -> {
            throw new InternalAuthenticationServiceException(
                    "db down", new DataAccessResourceFailureException("connection broken"));
        });
        assertThatThrownBy(() -> dbDown.login("hr1", "Abc@123"))
                .isInstanceOf(AuthenticationInfrastructureException.class)
                .hasCauseInstanceOf(InternalAuthenticationServiceException.class);

        var transientBusy = service(auth -> {
            throw new InternalAuthenticationServiceException(
                    "busy", new CannotGetJdbcConnectionException("sqlite busy"));
        });
        assertThatThrownBy(() -> transientBusy.login("hr1", "Abc@123"))
                .isInstanceOf(AuthenticationInfrastructureException.class);

        var providerMissing = service(auth -> {
            throw new ProviderNotFoundException("no provider");
        });
        assertThatThrownBy(() -> providerMissing.login("hr1", "Abc@123"))
                .isInstanceOf(AuthenticationInfrastructureException.class);

        var lockEx = service(auth -> {
            throw new InternalAuthenticationServiceException("lock", new CannotAcquireLockException("busy"));
        });
        assertThatThrownBy(() -> lockEx.login("hr1", "Abc@123"))
                .isInstanceOf(AuthenticationInfrastructureException.class);
    }

    @Test
    void usesNormalizedJwtPropertiesScopeAcrossCustomAndBlankConfiguration() {
        var revocationStore = new RecordingRevocationStore();
        var customJwt = new JwtProperties("acme-salary", Duration.ofMinutes(15), "  hr-custom  ");
        var customService = new AuthenticationService(
                auth -> UsernamePasswordAuthenticationToken.authenticated(
                        auth.getName().toLowerCase(), null, Set.of()),
                (subject, scopes) -> new IssuedToken("jwt-" + subject + "-" + String.join(",", scopes), "Bearer", 900),
                revocationStore,
                customJwt,
                limiter());

        IssuedToken token = customService.login("  HR1  ", "Abc@123");
        assertThat(token.accessToken()).isEqualTo("jwt-hr1-hr-custom");
        assertThat(token.tokenType()).isEqualTo("Bearer");
        assertThat(token.expiresInSeconds()).isEqualTo(900);

        var blankScopeJwt = new JwtProperties("acme-salary", Duration.ofMinutes(15), "   ");
        var blankScopeService = new AuthenticationService(
                auth -> UsernamePasswordAuthenticationToken.authenticated(auth.getName(), null, Set.of()),
                (subject, scopes) -> new IssuedToken("jwt-" + String.join(",", scopes), "Bearer", 900),
                revocationStore,
                blankScopeJwt,
                limiter());
        assertThat(blankScopeService.login("hr1", "Abc@123").accessToken()).isEqualTo("jwt-hr");

        Instant expiry = Instant.parse("2026-01-01T10:15:00Z");
        customService.logout("hr1", "jti-123", expiry);
        assertThat(revocationStore.revoked).containsEntry("jti-123", expiry);
    }

    @Test
    void throttlesRepeatedFailuresBeforeInvokingAuthenticationManagerAndIgnoresInfrastructureFaults() {
        var authCalls = new AtomicInteger();
        var throttleProps = new LoginThrottleProperties(true, 2, Duration.ofSeconds(60), Duration.ofSeconds(60), 10, 10, 100);
        var limiter = new LoginAttemptLimiter(Clock.systemUTC(), throttleProps);
        var service = new AuthenticationService(
                auth -> {
                    authCalls.incrementAndGet();
                    if ("infra-down".equals(auth.getName())) {
                        throw new InternalAuthenticationServiceException(
                                "db down", new DataAccessResourceFailureException("offline"));
                    }
                    throw new BadCredentialsException("bad");
                },
                (subject, scopes) -> new IssuedToken("tok", "Bearer", 900),
                new RecordingRevocationStore(),
                DEFAULT_JWT_PROPERTIES,
                limiter);

        for (int i = 0; i < 3; i++) {
            assertThatThrownBy(() -> service.login("infra-down", "secret", "10.0.0.1"))
                    .isInstanceOf(AuthenticationInfrastructureException.class);
        }

        assertThatThrownBy(() -> service.login("hr1", "wrong", "10.0.0.1"))
                .isInstanceOf(InvalidCredentialsException.class);
        assertThatThrownBy(() -> service.login("hr1", "wrong", "10.0.0.1"))
                .isInstanceOf(InvalidCredentialsException.class);
        int callsBeforeThrottle = authCalls.get();

        assertThatThrownBy(() -> service.login("hr1", "Abc@123", "10.0.0.1"))
                .isInstanceOf(LoginThrottledException.class);
        assertThat(authCalls.get()).isEqualTo(callsBeforeThrottle);
    }

    private static AuthenticationService service(AuthenticationManager authManager) {
        return new AuthenticationService(
                authManager,
                (subject, scopes) -> new IssuedToken("tok", "Bearer", 900),
                new RecordingRevocationStore(),
                DEFAULT_JWT_PROPERTIES,
                limiter());
    }

    private static LoginAttemptLimiter limiter() {
        return new LoginAttemptLimiter(Clock.systemUTC(), LoginThrottleProperties.defaults());
    }

    private static final class RecordingRevocationStore implements TokenRevocationStore {
        private final Map<String, Instant> revoked = new HashMap<>();

        @Override
        public void revoke(String tokenId, Instant expiresAt) {
            revoked.put(tokenId, expiresAt);
        }

        @Override
        public boolean isRevoked(String tokenId) {
            return revoked.containsKey(tokenId);
        }
    }
}
