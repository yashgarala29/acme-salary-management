package com.acme.salary.employee.application;

import java.util.Map;

public final class EmployeeValidationException extends RuntimeException {

    private final Map<String, String> fieldErrors;

    public EmployeeValidationException(Map<String, String> fieldErrors) {
        super("Invalid employee request");
        this.fieldErrors = Map.copyOf(fieldErrors);
    }

    public Map<String, String> fieldErrors() {
        return fieldErrors;
    }
}
