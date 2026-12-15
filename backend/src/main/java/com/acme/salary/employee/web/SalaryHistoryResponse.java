package com.acme.salary.employee.web;

import java.time.Instant;

import com.acme.salary.employee.domain.SalaryChange;
import com.acme.salary.employee.domain.SalaryChange.ChangeType;

record SalaryHistoryResponse(
        int version,
        String previousAmount,
        String newAmount,
        String currency,
        String changeAmount,
        String changePercentage,
        ChangeType changeType,
        String reason,
        String changedBy,
        Instant changedAt) {

    static SalaryHistoryResponse from(SalaryChange change) {
        var previous = change.previousSalary();
        var next = change.newSalary();
        var delta = change.delta();
        return new SalaryHistoryResponse(change.version(), previous == null ? null : previous.amount(),
                next.amount(), next.currency(),
                delta.amount() == null ? null : delta.amount().toPlainString(),
                delta.percentage() == null ? null : delta.percentage().toPlainString(),
                delta.type(), change.reason(), change.changedBy(), change.changedAt());
    }
}
