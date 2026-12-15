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
        Instant updatedAt) {}
