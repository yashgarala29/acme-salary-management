package com.acme.salary.authentication;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

import static org.assertj.core.api.Assertions.assertThat;

class RevokedTokensTest {

    @Test
    void revokesTokenUntilExpiryAndPrunesExpiredEntries() {
        var clock = new MutableClock(Instant.parse("2026-01-01T10:00:00Z"));
        var revokedTokens = new RevokedTokens(clock);

        Jwt first = jwt("token-1", clock.instant().plus(Duration.ofMinutes(15)));
        Jwt second = jwt("token-2", clock.instant().plus(Duration.ofMinutes(30)));

        assertThat(revokedTokens.validate(first).hasErrors()).isFalse();

        revokedTokens.revoke(first);
        assertThat(revokedTokens.size()).isEqualTo(1);
        assertThat(revokedTokens.validate(first).hasErrors()).isTrue();
        assertThat(revokedTokens.validate(second).hasErrors()).isFalse();

        clock.advance(Duration.ofMinutes(16));
        assertThat(revokedTokens.validate(first).hasErrors()).isTrue();

        revokedTokens.revoke(second);
        assertThat(revokedTokens.size()).isEqualTo(1);
        assertThat(revokedTokens.validate(second).hasErrors()).isTrue();
    }

    @Test
    void rejectsTokensMissingIdOrExpiryAndIgnoresInvalidRevocations() {
        var clock = new MutableClock(Instant.parse("2026-01-01T10:00:00Z"));
        var revokedTokens = new RevokedTokens(clock);

        Jwt missingId = Jwt.withTokenValue("t")
                .header("alg", "HS256")
                .expiresAt(clock.instant().plus(Duration.ofMinutes(5)))
                .build();
        Jwt missingExpiry = Jwt.withTokenValue("t")
                .header("alg", "HS256")
                .jti("token-no-exp")
                .build();
        Jwt alreadyExpired = jwt("expired", clock.instant().minusSeconds(1));

        assertThat(revokedTokens.validate(null).hasErrors()).isTrue();
        assertThat(revokedTokens.validate(missingId).hasErrors()).isTrue();
        assertThat(revokedTokens.validate(missingExpiry).hasErrors()).isTrue();
        assertThat(revokedTokens.validate(alreadyExpired).hasErrors()).isTrue();

        revokedTokens.revoke(null);
        revokedTokens.revoke(missingId);
        revokedTokens.revoke(missingExpiry);
        revokedTokens.revoke(alreadyExpired);
        assertThat(revokedTokens.size()).isZero();
    }

    private static Jwt jwt(String id, Instant expiresAt) {
        return Jwt.withTokenValue("token-" + id)
                .header("alg", "HS256")
                .jti(id)
                .subject("hr1")
                .expiresAt(expiresAt)
                .build();
    }

    private static final class MutableClock extends Clock {
        private Instant current;

        private MutableClock(Instant initial) {
            this.current = initial;
        }

        void advance(Duration duration) {
            current = current.plus(duration);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }
    }
}
