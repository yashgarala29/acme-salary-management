package com.acme.salary.configuration.security;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties governing in-memory login attempt throttling.
 *
 * @param enabled           whether login attempt throttling is enforced
 * @param maxAttempts       maximum failed attempts per client/account pair within {@code window}
 * @param window            sliding observation window for failed login attempts
 * @param lockDuration      temporary restriction duration once any limit is reached
 * @param clientMaxAttempts maximum failed attempts per client IP across all usernames within {@code window}
 * @param accountMaxAttempts maximum failed attempts per username across all client IPs within {@code window}
 * @param maxTrackedEntries hard upper bound on in-memory throttle state entries
 */
@ConfigurationProperties(prefix = "acme.security.login-throttle")
public record LoginThrottleProperties(
        Boolean enabled,
        Integer maxAttempts,
        Duration window,
        Duration lockDuration,
        Integer clientMaxAttempts,
        Integer accountMaxAttempts,
        Integer maxTrackedEntries) {

    private static final int DEFAULT_MAX_ATTEMPTS = 5;
    private static final Duration DEFAULT_WINDOW = Duration.ofSeconds(60);
    private static final Duration DEFAULT_LOCK_DURATION = Duration.ofSeconds(60);
    private static final int DEFAULT_CLIENT_MULTIPLIER = 5;
    private static final int DEFAULT_ACCOUNT_MULTIPLIER = 3;
    private static final int DEFAULT_MAX_TRACKED_ENTRIES = 10_000;

    public LoginThrottleProperties {
        enabled = enabled == null ? Boolean.TRUE : enabled;
        int normalizedMaxAttempts = (maxAttempts == null || maxAttempts <= 0) ? DEFAULT_MAX_ATTEMPTS : maxAttempts;
        maxAttempts = normalizedMaxAttempts;
        window = (window == null || window.isNegative() || window.isZero()) ? DEFAULT_WINDOW : window;
        lockDuration = (lockDuration == null || lockDuration.isNegative() || lockDuration.isZero())
                ? DEFAULT_LOCK_DURATION
                : lockDuration;
        clientMaxAttempts = (clientMaxAttempts == null || clientMaxAttempts < normalizedMaxAttempts)
                ? Math.max(normalizedMaxAttempts, normalizedMaxAttempts * DEFAULT_CLIENT_MULTIPLIER)
                : clientMaxAttempts;
        accountMaxAttempts = (accountMaxAttempts == null || accountMaxAttempts < normalizedMaxAttempts)
                ? Math.max(normalizedMaxAttempts, normalizedMaxAttempts * DEFAULT_ACCOUNT_MULTIPLIER)
                : accountMaxAttempts;
        maxTrackedEntries = (maxTrackedEntries == null || maxTrackedEntries <= 0)
                ? DEFAULT_MAX_TRACKED_ENTRIES
                : maxTrackedEntries;
    }

    public static LoginThrottleProperties defaults() {
        return new LoginThrottleProperties(true, null, null, null, null, null, null);
    }

    public boolean isEnabled() {
        return Boolean.TRUE.equals(enabled);
    }
}
