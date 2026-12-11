package com.acme.salary.authentication.security;

import java.time.Clock;
import java.util.Objects;

import com.acme.salary.authentication.application.TokenRevocationStore;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

/**
 * Spring Security {@link OAuth2TokenValidator} rejecting expired, incomplete, or revoked JWTs.
 */
@Slf4j
@Component
public class RevokedJwtValidator implements OAuth2TokenValidator<Jwt> {

    private static final OAuth2Error INVALID_TOKEN = new OAuth2Error("invalid_token");

    private final TokenRevocationStore revocationStore;
    private final Clock clock;

    public RevokedJwtValidator(TokenRevocationStore revocationStore, Clock clock) {
        this.revocationStore = Objects.requireNonNull(revocationStore);
        this.clock = Objects.requireNonNull(clock);
    }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt token) {
        if (token == null || token.getId() == null || token.getExpiresAt() == null) {
            log.debug("Rejected JWT validation: missing required claims");
            return OAuth2TokenValidatorResult.failure(INVALID_TOKEN);
        }
        if (!token.getExpiresAt().isAfter(clock.instant())) {
            log.debug("Rejected JWT validation: token expired");
            return OAuth2TokenValidatorResult.failure(INVALID_TOKEN);
        }
        if (revocationStore.isRevoked(token.getId())) {
            log.debug("Rejected JWT validation: token revoked");
            return OAuth2TokenValidatorResult.failure(INVALID_TOKEN);
        }
        return OAuth2TokenValidatorResult.success();
    }
}
