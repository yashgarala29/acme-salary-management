package com.acme.salary.authentication.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.Set;

import com.acme.salary.authentication.application.TokenRevocationStore;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

import static org.assertj.core.api.Assertions.assertThat;

class RevokedJwtValidatorTest {

    private static final Instant NOW = Instant.parse("2026-01-01T10:00:00Z");

    @Test
    void acceptsValidUnrevokedJwtAndRejectsRevokedJwt() {
        var store = new FakeRevocationStore();
        var validator = new RevokedJwtValidator(store, Clock.fixed(NOW, ZoneOffset.UTC));
        Jwt jwt = jwt("token-1", NOW.plus(Duration.ofMinutes(15)));

        assertThat(validator.validate(jwt).hasErrors()).isFalse();

        store.revoke("token-1", NOW.plus(Duration.ofMinutes(15)));
        assertThat(validator.validate(jwt).hasErrors()).isTrue();
    }

    @Test
    void rejectsNullExpiredOrIncompleteJwts() {
        var store = new FakeRevocationStore();
        var validator = new RevokedJwtValidator(store, Clock.fixed(NOW, ZoneOffset.UTC));

        Jwt missingId = Jwt.withTokenValue("t")
                .header("alg", "HS256")
                .expiresAt(NOW.plus(Duration.ofMinutes(5)))
                .build();
        Jwt missingExpiry = Jwt.withTokenValue("t")
                .header("alg", "HS256")
                .jti("no-exp")
                .build();
        Jwt expired = jwt("expired", NOW.minusSeconds(1));

        assertThat(validator.validate(null).hasErrors()).isTrue();
        assertThat(validator.validate(missingId).hasErrors()).isTrue();
        assertThat(validator.validate(missingExpiry).hasErrors()).isTrue();
        assertThat(validator.validate(expired).hasErrors()).isTrue();
    }

    private static Jwt jwt(String id, Instant expiresAt) {
        return Jwt.withTokenValue("token-" + id)
                .header("alg", "HS256")
                .jti(id)
                .subject("hr1")
                .expiresAt(expiresAt)
                .build();
    }

    private static final class FakeRevocationStore implements TokenRevocationStore {
        private final Set<String> revokedIds = new HashSet<>();

        @Override
        public void revoke(String tokenId, Instant expiresAt) {
            revokedIds.add(tokenId);
        }

        @Override
        public boolean isRevoked(String tokenId) {
            return revokedIds.contains(tokenId);
        }
    }
}
