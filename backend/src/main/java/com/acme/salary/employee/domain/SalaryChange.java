package com.acme.salary.employee.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Objects;

public record SalaryChange(
        int version,
        AnnualSalary previousSalary,
        AnnualSalary newSalary,
        String reason,
        String changedBy,
        Instant changedAt) {

    public static final String STARTING_SALARY_REASON = "Starting salary";

    public SalaryChange {
        Objects.requireNonNull(newSalary, "New salary is required");
        if (previousSalary != null && (previousSalary.equals(newSalary)
                || !previousSalary.currency().equals(newSalary.currency()))) {
            throw new IllegalArgumentException("A salary revision must change the amount in the same currency");
        }
    }

    public Delta delta() {
        if (previousSalary == null) {
            return new Delta(null, null, ChangeType.INITIAL);
        }
        BigDecimal previous = previousSalary.decimalAmount();
        BigDecimal amount = newSalary.decimalAmount().subtract(previous);
        BigDecimal percentage = amount.movePointRight(2).divide(previous, 2, RoundingMode.HALF_UP);
        ChangeType type = amount.signum() > 0 ? ChangeType.INCREASE : ChangeType.DECREASE;
        return new Delta(amount, percentage, type);
    }

    public record Delta(BigDecimal amount, BigDecimal percentage, ChangeType type) {}

    public enum ChangeType {
        INITIAL, INCREASE, DECREASE
    }
}
