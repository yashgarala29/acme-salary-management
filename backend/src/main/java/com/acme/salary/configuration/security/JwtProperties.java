package com.acme.salary.configuration.security;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Externalized configuration properties for JWT issuance and validation.
 *
 * @param issuer        expected {@code iss} claim for issued tokens
 * @param tokenLifetime validity duration for newly issued access tokens
 * @param requiredScope scope authority required to access protected HR endpoints
 */
@ConfigurationProperties(prefix = "acme.security.jwt")
public record JwtProperties(
        String issuer,
        Duration tokenLifetime,
        String requiredScope) {

    private static final String DEFAULT_ISSUER = "acme-salary";
    private static final Duration DEFAULT_TOKEN_LIFETIME = Duration.ofMinutes(15);
    private static final String DEFAULT_REQUIRED_SCOPE = "hr";

    public JwtProperties {
        issuer = (issuer == null || issuer.isBlank()) ? DEFAULT_ISSUER : issuer.strip();
        tokenLifetime = (tokenLifetime == null || tokenLifetime.isNegative() || tokenLifetime.isZero())
                ? DEFAULT_TOKEN_LIFETIME
                : tokenLifetime;
        requiredScope = normalizeRequiredScope(requiredScope);
    }

    private static String normalizeRequiredScope(String rawScope) {
        if (rawScope == null || rawScope.isBlank()) {
            return DEFAULT_REQUIRED_SCOPE;
        }
        String normalized = rawScope.strip();
        if (normalized.chars().anyMatch(Character::isWhitespace)) {
            throw new IllegalArgumentException(
                    "acme.security.jwt.required-scope must be a single token without internal whitespace");
        }
        return normalized;
    }
}
