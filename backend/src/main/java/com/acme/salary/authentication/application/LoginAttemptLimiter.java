package com.acme.salary.authentication.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import com.acme.salary.configuration.security.LoginThrottleProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Single-instance, thread-safe in-memory login throttling policy combining per-(client, account),
 * per-client, and per-account sliding windows with bounded state eviction.
 */
@Slf4j
@Component
public class LoginAttemptLimiter {

    private final Clock clock;
    private final LoginThrottleProperties properties;
    private final Object lock = new Object();
    private final Map<ThrottleKey, AttemptBucket> buckets = new LinkedHashMap<>(64, 0.75f, true);

    public LoginAttemptLimiter(Clock clock, LoginThrottleProperties properties) {
        this.clock = Objects.requireNonNull(clock);
        this.properties = Objects.requireNonNull(properties);
    }

    /**
     * Fails with {@link LoginThrottledException} when any bucket for this client or account is temporarily locked.
     */
    public void ensureAllowed(String clientAddress, String username) {
        if (!properties.isEnabled()) {
            return;
        }
        String client = normalizeClient(clientAddress);
        String account = normalizeAccount(username);
        Instant now = clock.instant();

        Duration maxRemaining = Duration.ZERO;
        synchronized (lock) {
            for (ThrottleKey key : keys(client, account)) {
                AttemptBucket bucket = buckets.get(key);
                if (bucket == null) {
                    continue;
                }
                bucket.prune(now, properties.window());
                if (bucket.isEmpty()) {
                    buckets.remove(key);
                    continue;
                }
                if (bucket.lockedUntil != null && now.isBefore(bucket.lockedUntil)) {
                    Duration remaining = Duration.between(now, bucket.lockedUntil);
                    if (remaining.compareTo(maxRemaining) > 0) {
                        maxRemaining = remaining;
                    }
                }
            }
        }

        if (!maxRemaining.isZero()) {
            var throttled = new LoginThrottledException(maxRemaining);
            log.warn("HR login throttled retryAfterSeconds={}", throttled.retryAfterSeconds());
            throw throttled;
        }
    }

    /**
     * Records a failed credential verification and locks any bucket reaching its threshold.
     */
    public void recordFailure(String clientAddress, String username) {
        if (!properties.isEnabled()) {
            return;
        }
        String client = normalizeClient(clientAddress);
        String account = normalizeAccount(username);
        Instant now = clock.instant();

        synchronized (lock) {
            incrementBucket(ThrottleKey.clientAccount(client, account), properties.maxAttempts(), now);
            incrementBucket(ThrottleKey.client(client), properties.clientMaxAttempts(), now);
            incrementBucket(ThrottleKey.account(account), properties.accountMaxAttempts(), now);
        }
    }

    /**
     * Clears failure history accumulated by this client for the authenticated account without erasing
     * unrelated clients' failures.
     */
    public void recordSuccess(String clientAddress, String username) {
        if (!properties.isEnabled()) {
            return;
        }
        String client = normalizeClient(clientAddress);
        String account = normalizeAccount(username);
        Instant now = clock.instant();

        synchronized (lock) {
            ThrottleKey pairKey = ThrottleKey.clientAccount(client, account);
            AttemptBucket pairBucket = buckets.remove(pairKey);
            if (pairBucket != null) {
                pairBucket.prune(now, properties.window());
                int cleared = pairBucket.failureTimes.size();
                if (cleared > 0) {
                    decrementUnlocked(ThrottleKey.client(client), cleared, now);
                    decrementUnlocked(ThrottleKey.account(account), cleared, now);
                }
            }
        }
    }

    int trackedBucketCount() {
        synchronized (lock) {
            return buckets.size();
        }
    }

    private void incrementBucket(ThrottleKey key, int threshold, Instant now) {
        AttemptBucket bucket = buckets.get(key);
        if (bucket == null) {
            evictIfNeeded(now);
            bucket = new AttemptBucket();
            buckets.put(key, bucket);
        } else {
            bucket.prune(now, properties.window());
        }

        if (bucket.lockedUntil != null && now.isBefore(bucket.lockedUntil)) {
            return;
        }

        bucket.failureTimes.addLast(now);
        if (bucket.failureTimes.size() >= threshold) {
            bucket.lockedUntil = now.plus(properties.lockDuration());
            bucket.failureTimes.clear();
        }
    }

    private void decrementUnlocked(ThrottleKey key, int count, Instant now) {
        AttemptBucket bucket = buckets.get(key);
        if (bucket == null) {
            return;
        }
        bucket.prune(now, properties.window());
        if (bucket.lockedUntil == null) {
            for (int i = 0; i < count && !bucket.failureTimes.isEmpty(); i++) {
                bucket.failureTimes.removeFirst();
            }
        }
        if (bucket.isEmpty()) {
            buckets.remove(key);
        }
    }

    private void evictIfNeeded(Instant now) {
        if (buckets.size() < properties.maxTrackedEntries()) {
            return;
        }
        Iterator<Map.Entry<ThrottleKey, AttemptBucket>> cleanup = buckets.entrySet().iterator();
        while (cleanup.hasNext()) {
            Map.Entry<ThrottleKey, AttemptBucket> entry = cleanup.next();
            entry.getValue().prune(now, properties.window());
            if (entry.getValue().isEmpty()) {
                cleanup.remove();
            }
        }
        if (buckets.size() < properties.maxTrackedEntries()) {
            return;
        }
        Iterator<Map.Entry<ThrottleKey, AttemptBucket>> unlocked = buckets.entrySet().iterator();
        while (unlocked.hasNext() && buckets.size() >= properties.maxTrackedEntries()) {
            Map.Entry<ThrottleKey, AttemptBucket> candidate = unlocked.next();
            if (candidate.getValue().lockedUntil == null) {
                unlocked.remove();
            }
        }
        Iterator<Map.Entry<ThrottleKey, AttemptBucket>> fallback = buckets.entrySet().iterator();
        while (fallback.hasNext() && buckets.size() >= properties.maxTrackedEntries()) {
            fallback.next();
            fallback.remove();
        }
    }

    private static ThrottleKey[] keys(String client, String account) {
        return new ThrottleKey[]{
                ThrottleKey.clientAccount(client, account),
                ThrottleKey.client(client),
                ThrottleKey.account(account)
        };
    }

    private static String normalizeClient(String clientAddress) {
        return (clientAddress == null || clientAddress.isBlank()) ? "unknown" : clientAddress.trim();
    }

    private static String normalizeAccount(String username) {
        return (username == null || username.isBlank()) ? "" : username.trim().toLowerCase(Locale.ROOT);
    }

    private enum BucketKind {
        CLIENT_ACCOUNT,
        CLIENT,
        ACCOUNT
    }

    private record ThrottleKey(BucketKind kind, String primary, String secondary) {

        static ThrottleKey clientAccount(String client, String account) {
            return new ThrottleKey(BucketKind.CLIENT_ACCOUNT, client, account);
        }

        static ThrottleKey client(String client) {
            return new ThrottleKey(BucketKind.CLIENT, client, "");
        }

        static ThrottleKey account(String account) {
            return new ThrottleKey(BucketKind.ACCOUNT, account, "");
        }
    }

    private static final class AttemptBucket {

        private final Deque<Instant> failureTimes = new ArrayDeque<>();
        private Instant lockedUntil;

        void prune(Instant now, Duration window) {
            if (lockedUntil != null && !now.isBefore(lockedUntil)) {
                lockedUntil = null;
                failureTimes.clear();
            }
            Instant cutoff = now.minus(window);
            while (!failureTimes.isEmpty() && !failureTimes.peekFirst().isAfter(cutoff)) {
                failureTimes.removeFirst();
            }
        }

        boolean isEmpty() {
            return lockedUntil == null && failureTimes.isEmpty();
        }
    }
}
