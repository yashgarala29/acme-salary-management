package com.acme.salary.authentication.application;

import java.util.Map;

/**
 * Raised when a login request omits required credential fields.
 */
public final class MissingCredentialsException extends RuntimeException {

    private final Map<String, String> fieldErrors;

    public MissingCredentialsException(Map<String, String> fieldErrors) {
        super("Username and password are required");
        this.fieldErrors = Map.copyOf(fieldErrors);
    }

    public Map<String, String> fieldErrors() {
        return fieldErrors;
    }
}
