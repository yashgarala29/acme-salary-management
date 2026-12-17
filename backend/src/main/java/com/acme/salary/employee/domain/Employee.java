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

    public static boolean isValidDisplayName(String name) {
        return name != null && !name.isBlank() && name.codePointCount(0, name.length()) <= 100
                && name.indexOf(0) < 0;
    }

    public static boolean supportsCountry(String country) {
        return SupportedCountry.supports(country);
    }
}
