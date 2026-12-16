package com.acme.salary.authentication.persistence;

import java.util.regex.Pattern;

/**
 * Shared username syntax constraints aligned with {@code V1__create_app_user.sql}.
 */
public final class UsernamePolicy {

    public static final int MAX_LENGTH = 64;
    private static final Pattern ALLOWED_PATTERN = Pattern.compile("^[a-zA-Z0-9._-]{1,64}$");

    private UsernamePolicy() {
    }

    /**
     * Validates a pre-trimmed username against the {@code app_user} column constraints.
     */
    public static boolean isValid(String username) {
        return username != null && ALLOWED_PATTERN.matcher(username).matches();
    }
}
