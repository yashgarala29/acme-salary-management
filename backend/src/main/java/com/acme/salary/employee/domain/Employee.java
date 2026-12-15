package com.acme.salary.employee.domain;

import java.time.Instant;
import java.util.Set;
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

    private static final Set<String> SUPPORTED_COUNTRIES = Set.of("IN", "US", "GB");

    public static boolean supportsCountry(String country) {
        return country != null && SUPPORTED_COUNTRIES.contains(country);
    }
}
