package com.acme.salary.employee.application;

public final class StaleEmployeeVersionException extends RuntimeException {

    public StaleEmployeeVersionException() {
        super("This employee was updated by another user. Reload the latest details before saving again.");
    }
}
