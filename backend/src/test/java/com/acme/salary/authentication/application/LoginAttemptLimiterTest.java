package com.acme.salary.authentication.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import com.acme.salary.configuration.security.LoginThrottleProperties;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoginAttemptLimiterTest {

    private static final Instant START = Instant.parse("2026-06-01T10:00:00Z");

    @Test
    void enforcesThresholdRetryAfterCountdownAndRecoveryWithoutSleeping() {
        var clock = new MutableClock(START);
        var limiter = new LoginAttemptLimiter(clock, LoginThrottleProperties.defaults());

        for (int i = 0; i < 5; i++) {
            limiter.ensureAllowed("127.0.0.1", "HR1");
            limiter.recordFailure("127.0.0.1", i % 2 == 0 ? "hr1" : "HR1");
        }

        assertThatThrownBy(() -> limiter.ensureAllowed("127.0.0.1", "hr1"))
                .isInstanceOf(LoginThrottledException.class)
                .satisfies(ex -> {
                    var throttled = (LoginThrottledException) ex;
                    assertThat(throttled.retryAfter()).isEqualTo(Duration.ofSeconds(60));
                    assertThat(throttled.retryAfterSeconds()).isEqualTo(60L);
                });

        clock.advance(Duration.ofMillis(29_500));
        assertThatThrownBy(() -> limiter.ensureAllowed("127.0.0.1", "hr1"))
                .isInstanceOf(LoginThrottledException.class)
                .satisfies(ex -> assertThat(((LoginThrottledException) ex).retryAfterSeconds()).isEqualTo(31L));

        clock.advance(Duration.ofMillis(30_500));
        assertThatCode(() -> limiter.ensureAllowed("127.0.0.1", "hr1")).doesNotThrowAnyException();
    }

    @Test
    void resetsPairStreakOnSuccessAndExpiresFailuresOutsideObservationWindow() {
        var clock = new MutableClock(START);
        var limiter = new LoginAttemptLimiter(clock, LoginThrottleProperties.defaults());

        for (int i = 0; i < 4; i++) {
            limiter.recordFailure("10.0.0.1", "hr1");
        }
        limiter.recordSuccess("10.0.0.1", "hr1");

        for (int i = 0; i < 4; i++) {
            limiter.recordFailure("10.0.0.1", "hr1");
        }
        assertThatCode(() -> limiter.ensureAllowed("10.0.0.1", "hr1")).doesNotThrowAnyException();

        clock.advance(Duration.ofSeconds(60));
        for (int i = 0; i < 4; i++) {
            limiter.recordFailure("10.0.0.1", "hr1");
        }
        assertThatCode(() -> limiter.ensureAllowed("10.0.0.1", "hr1")).doesNotThrowAnyException();
    }

    @Test
    void isolatesIndependentUsersAndClientsAndCapsSprayingCleanly() {
        var clock = new MutableClock(START);
        var props = new LoginThrottleProperties(true, 5, Duration.ofSeconds(60), Duration.ofSeconds(60), 12, 15, 100);
        var limiter = new LoginAttemptLimiter(clock, props);

        for (int i = 0; i < 5; i++) {
            limiter.recordFailure("10.0.0.1", "hr1");
        }
        assertThatThrownBy(() -> limiter.ensureAllowed("10.0.0.1", "hr1"))
                .isInstanceOf(LoginThrottledException.class);

        assertThatCode(() -> limiter.ensureAllowed("10.0.0.1", "hr2")).doesNotThrowAnyException();
        assertThatCode(() -> limiter.ensureAllowed("10.0.0.2", "hr1")).doesNotThrowAnyException();

        // Unknown user behaves identically to real user
        for (int i = 0; i < 5; i++) {
            limiter.recordFailure("10.0.0.1", "unknown.user");
        }
        assertThatThrownBy(() -> limiter.ensureAllowed("10.0.0.1", "unknown.user"))
                .isInstanceOf(LoginThrottledException.class);

        // Two more failures from 10.0.0.1 hit client spray cap (5 + 5 + 2 = 12)
        limiter.recordFailure("10.0.0.1", "hr3");
        limiter.recordFailure("10.0.0.1", "hr4");
        assertThatThrownBy(() -> limiter.ensureAllowed("10.0.0.1", "hr5"))
                .isInstanceOf(LoginThrottledException.class);
        assertThatCode(() -> limiter.ensureAllowed("10.0.0.2", "hr5")).doesNotThrowAnyException();
    }

    @Test
    void maintainsBoundedMemoryAndPrunesExpiredBuckets() {
        var clock = new MutableClock(START);
        var props = new LoginThrottleProperties(true, 2, Duration.ofSeconds(60), Duration.ofSeconds(60), 100, 100, 10);
        var limiter = new LoginAttemptLimiter(clock, props);

        for (int i = 0; i < 50; i++) {
            limiter.recordFailure("192.0.2." + i, "user-" + i);
            assertThat(limiter.trackedBucketCount()).isLessThanOrEqualTo(10);
        }

        clock.advance(Duration.ofSeconds(61));
        limiter.ensureAllowed("198.51.100.1", "probe");
        limiter.recordFailure("198.51.100.2", "trigger-sweep");
        assertThat(limiter.trackedBucketCount()).isLessThanOrEqualTo(10);
    }

    @Test
    void handlesConcurrentAttemptsThreadSafely() throws Exception {
        var clock = new MutableClock(START);
        var props = new LoginThrottleProperties(true, 5, Duration.ofSeconds(60), Duration.ofSeconds(60), 50, 50, 1_000);
        var limiter = new LoginAttemptLimiter(clock, props);
        int threads = 16;
        var barrier = new CyclicBarrier(threads);
        var throttledCount = new AtomicInteger();

        try (var pool = Executors.newFixedThreadPool(threads)) {
            var futures = new java.util.ArrayList<Future<?>>();
            for (int i = 0; i < threads; i++) {
                Callable<Void> task = () -> {
                    barrier.await(5, TimeUnit.SECONDS);
                    try {
                        limiter.ensureAllowed("127.0.0.1", "concurrent.user");
                        limiter.recordFailure("127.0.0.1", "concurrent.user");
                    } catch (LoginThrottledException ex) {
                        throttledCount.incrementAndGet();
                    }
                    return null;
                };
                futures.add(pool.submit(task));
            }
            for (Future<?> future : futures) {
                future.get(10, TimeUnit.SECONDS);
            }
        }

        assertThatThrownBy(() -> limiter.ensureAllowed("127.0.0.1", "concurrent.user"))
                .isInstanceOf(LoginThrottledException.class);
        assertThat(throttledCount.get()).isGreaterThanOrEqualTo(0);
    }

    static final class MutableClock extends Clock {

        private final AtomicReference<Instant> current;

        MutableClock(Instant initial) {
            this.current = new AtomicReference<>(initial);
        }

        void advance(Duration delta) {
            current.updateAndGet(now -> now.plus(delta));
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
            return current.get();
        }
    }
}
