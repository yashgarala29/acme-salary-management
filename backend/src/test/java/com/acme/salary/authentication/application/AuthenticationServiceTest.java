package com.acme.salary.authentication.application;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuthenticationServiceTest {

    @Test
    void rejectsMissingUsernameOrPasswordWithFieldErrors() {
        var service = service(authentication -> authentication);

        assertThatThrownBy(() -> service.login("  ", ""))
                .isInstanceOf(MissingCredentialsException.class)
                .satisfies(ex -> {
                    var missing = (MissingCredentialsException) ex;
                    assertThat(missing.fieldErrors()).containsKeys("username", "password");
                });
    }

    @Test
    void mapsBadCredentialsToInvalidCredentialsException() {
        var service = service(authentication -> {
            throw new BadCredentialsException("bad");
        });

        assertThatThrownBy(() -> service.login("hr1", "wrong"))
                .isInstanceOf(InvalidCredentialsException.class);
    }

    @Test
    void issuesScopedTokenForTrimmedAuthenticatedPrincipalAndRevokesOnLogout() {
        var revocationStore = new RecordingRevocationStore();
        var service = new AuthenticationService(
                auth -> UsernamePasswordAuthenticationToken.authenticated(
                        auth.getName().toLowerCase(), null, Set.of()),
                (subject, scopes) -> new IssuedToken("jwt-" + subject + "-" + String.join(",", scopes), "Bearer", 900),
                revocationStore,
                "hr");

        IssuedToken token = service.login("  HR1  ", "Abc@123");
        assertThat(token.accessToken()).isEqualTo("jwt-hr1-hr");
        assertThat(token.tokenType()).isEqualTo("Bearer");
        assertThat(token.expiresInSeconds()).isEqualTo(900);

        Instant expiry = Instant.parse("2026-01-01T10:15:00Z");
        service.logout("hr1", "jti-123", expiry);
        assertThat(revocationStore.revoked).containsEntry("jti-123", expiry);
    }

    private static AuthenticationService service(AuthenticationManager authManager) {
        return new AuthenticationService(
                authManager,
                (subject, scopes) -> new IssuedToken("tok", "Bearer", 900),
                new RecordingRevocationStore(),
                "hr");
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
