package com.acme.salary.employee.domain;

import java.time.Instant;
import java.util.UUID;

public record Employee(
        UUID id,
        String employeeCode,
        String displayName,
        String country,
        String department,
        AnnualSalary salary,
        int version,
        Instant createdAt,
        Instant updatedAt) {

    public static boolean supportsCountry(String country) {
        return SupportedCountry.supports(country);
    }
}
