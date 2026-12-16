package com.acme.salary.authentication.application;

import java.time.Duration;
import java.util.Objects;

/**
 * Raised when failed login attempts exceed configured throttling limits.
 */
public final class LoginThrottledException extends RuntimeException {

    private final Duration retryAfter;

    public LoginThrottledException(Duration retryAfter) {
        super("Too many login attempts. Please try again later.");
        this.retryAfter = Objects.requireNonNull(retryAfter, "retryAfter must not be null");
    }

    public Duration retryAfter() {
        return retryAfter;
    }

    public long retryAfterSeconds() {
        long millis = Math.max(1L, retryAfter.toMillis());
        return (millis + 999L) / 1000L;
    }
}
