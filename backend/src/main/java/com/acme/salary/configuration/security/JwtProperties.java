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
        issuer = (issuer == null || issuer.isBlank()) ? DEFAULT_ISSUER : issuer.trim();
        tokenLifetime = (tokenLifetime == null || tokenLifetime.isNegative() || tokenLifetime.isZero())
                ? DEFAULT_TOKEN_LIFETIME
                : tokenLifetime;
        requiredScope = (requiredScope == null || requiredScope.isBlank())
                ? DEFAULT_REQUIRED_SCOPE
                : requiredScope.trim();
    }
}
