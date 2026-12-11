package com.acme.salary.authentication.security;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

import com.acme.salary.authentication.application.TokenRevocationStore;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Single-instance in-memory {@link TokenRevocationStore} that prunes expired entries on writes.
 */
@Slf4j
@Component
public class InMemoryTokenRevocationStore implements TokenRevocationStore {

    private final ConcurrentHashMap<String, Instant> revokedUntil = new ConcurrentHashMap<>();
    private final Clock clock;

    public InMemoryTokenRevocationStore(Clock clock) {
        this.clock = Objects.requireNonNull(clock);
    }

    @Override
    public void revoke(String tokenId, Instant expiresAt) {
        if (tokenId == null || tokenId.isBlank() || expiresAt == null) {
            log.warn("Ignored incomplete token during revocation");
            return;
        }
        Instant now = clock.instant();
        int before = revokedUntil.size();
        revokedUntil.values().removeIf(expiry -> !expiry.isAfter(now));
        int pruned = Math.max(0, before - revokedUntil.size());
        if (expiresAt.isAfter(now)) {
            revokedUntil.put(tokenId, expiresAt);
            log.debug("Revoked active token (prunedExpired={}, activeRevocations={})", pruned, revokedUntil.size());
        } else {
            log.debug("Skipped revoking already-expired token (prunedExpired={})", pruned);
        }
    }

    @Override
    public boolean isRevoked(String tokenId) {
        if (tokenId == null || tokenId.isBlank()) {
            return false;
        }
        Instant expiry = revokedUntil.get(tokenId);
        return expiry != null && expiry.isAfter(clock.instant());
    }

    int activeCount() {
        return revokedUntil.size();
    }
}
