package com.acme.salary.authentication.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class InMemoryTokenRevocationStoreTest {

    @Test
    void revokesActiveTokenUntilExpiryAndPrunesExpiredEntriesOnNextWrite() {
        var clock = new MutableClock(Instant.parse("2026-01-01T10:00:00Z"));
        var store = new InMemoryTokenRevocationStore(clock);

        store.revoke("token-1", clock.instant().plus(Duration.ofMinutes(15)));
        assertThat(store.isRevoked("token-1")).isTrue();
        assertThat(store.isRevoked("token-2")).isFalse();
        assertThat(store.activeCount()).isEqualTo(1);

        clock.advance(Duration.ofMinutes(16));
        assertThat(store.isRevoked("token-1")).isFalse();

        store.revoke("token-2", clock.instant().plus(Duration.ofMinutes(15)));
        assertThat(store.activeCount()).isEqualTo(1);
        assertThat(store.isRevoked("token-2")).isTrue();
    }

    @Test
    void ignoresIncompleteOrAlreadyExpiredRevocations() {
        var clock = new MutableClock(Instant.parse("2026-01-01T10:00:00Z"));
        var store = new InMemoryTokenRevocationStore(clock);

        store.revoke(null, clock.instant().plusSeconds(60));
        store.revoke("   ", clock.instant().plusSeconds(60));
        store.revoke("missing-exp", null);
        store.revoke("expired", clock.instant().minusSeconds(1));

        assertThat(store.activeCount()).isZero();
        assertThat(store.isRevoked(null)).isFalse();
        assertThat(store.isRevoked("   ")).isFalse();
        assertThat(store.isRevoked("expired")).isFalse();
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
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }
    }
}
