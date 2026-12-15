package com.acme.salary.employee.application;

public final class DuplicateEmployeeCodeException extends RuntimeException {

    public DuplicateEmployeeCodeException() {
        super("Employee code already exists");
    }
}
