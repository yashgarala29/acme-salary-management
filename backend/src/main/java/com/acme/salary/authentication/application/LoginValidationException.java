package com.acme.salary.authentication.application;

import java.util.Map;

/**
 * Raised when a login request violates required field or format bounds.
 */
public final class LoginValidationException extends RuntimeException {

    private final Map<String, String> fieldErrors;

    public LoginValidationException(Map<String, String> fieldErrors) {
        super("Invalid login input");
        this.fieldErrors = Map.copyOf(fieldErrors);
    }

    public Map<String, String> fieldErrors() {
        return fieldErrors;
    }
}
