package com.acme.salary.authentication;

import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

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
            return;
        }
        Instant now = clock.instant();
        revokedUntil.values().removeIf(expiry -> !expiry.isAfter(now));
        if (token.getExpiresAt().isAfter(now)) {
            revokedUntil.put(token.getId(), token.getExpiresAt());
        }
    }

    int size() {
        return revokedUntil.size();
    }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt token) {
        if (token == null || token.getId() == null || token.getExpiresAt() == null
                || !token.getExpiresAt().isAfter(clock.instant())
                || revokedUntil.containsKey(token.getId())) {
            return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"));
        }
        return OAuth2TokenValidatorResult.success();
    }
}
