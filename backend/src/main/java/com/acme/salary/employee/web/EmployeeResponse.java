package com.acme.salary.employee.web;

import java.time.Instant;
import java.util.UUID;

import com.acme.salary.employee.domain.Employee;

record EmployeeResponse(
        UUID id,
        String employeeCode,
        String displayName,
        String country,
        String department,
        String currency,
        String annualAmount,
        int version,
        Instant createdAt,
        Instant updatedAt) {

    static EmployeeResponse from(Employee employee) {
        return new EmployeeResponse(employee.id(), employee.employeeCode(), employee.displayName(),
                employee.country(), employee.department(), employee.salary().currency(), employee.salary().amount(),
                employee.version(), employee.createdAt(), employee.updatedAt());
    }
}
