package com.acme.salary.shared.web;

import java.util.Map;
import java.util.Objects;

/**
 * Standard REST error payload shared across all API endpoints.
 *
 * @param code        machine-readable error code
 * @param message     human-readable summary safe to display to callers
 * @param fieldErrors field-level validation messages keyed by property name
 */
public record ApiError(String code, String message, Map<String, String> fieldErrors) {

    public ApiError {
        Objects.requireNonNull(code, "code must not be null");
        Objects.requireNonNull(message, "message must not be null");
        fieldErrors = (fieldErrors == null) ? Map.of() : Map.copyOf(fieldErrors);
    }

    public static ApiError of(String code, String message) {
        return new ApiError(code, message, Map.of());
    }
}
