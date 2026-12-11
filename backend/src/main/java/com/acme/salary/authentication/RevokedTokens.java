package com.acme.salary.authentication;

import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class RevokedTokens implements OAuth2TokenValidator<Jwt> {

    private final ConcurrentHashMap<String, Instant> revokedUntil = new ConcurrentHashMap<>();
    private final Clock clock;

    @Autowired
    public RevokedTokens(Clock clock) {
        this.clock = clock;
    }

    RevokedTokens() {
        this(Clock.systemUTC());
    }

    void revoke(Jwt token) {
        if (token == null || token.getId() == null || token.getExpiresAt() == null) {
            log.warn("Ignored incomplete token during revocation");
            return;
        }
        Instant now = clock.instant();
        int before = revokedUntil.size();
        revokedUntil.values().removeIf(expiry -> !expiry.isAfter(now));
        int pruned = Math.max(0, before - revokedUntil.size());
        if (token.getExpiresAt().isAfter(now)) {
            revokedUntil.put(token.getId(), token.getExpiresAt());
            log.debug("Revoked active JWT for subject={} (prunedExpired={}, activeRevocations={})",
                    token.getSubject(), pruned, revokedUntil.size());
        } else {
            log.debug("Skipped revoking already-expired JWT for subject={} (prunedExpired={})",
                    token.getSubject(), pruned);
        }
    }

    int size() {
        return revokedUntil.size();
    }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt token) {
        if (token == null || token.getId() == null || token.getExpiresAt() == null) {
            log.debug("Rejected JWT validation: missing required claims");
            return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"));
        }
        if (!token.getExpiresAt().isAfter(clock.instant())) {
            log.debug("Rejected JWT validation: token expired");
            return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"));
        }
        if (revokedUntil.containsKey(token.getId())) {
            log.debug("Rejected JWT validation: token revoked");
            return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"));
        }
        return OAuth2TokenValidatorResult.success();
    }
}
