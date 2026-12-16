package com.acme.salary.reporting.domain;

import java.math.BigDecimal;

public record PaySummary(
        String currency,
        long employeeCount,
        BigDecimal totalAnnualPay,
        BigDecimal minAnnualPay,
        BigDecimal averageAnnualPay,
        BigDecimal maxAnnualPay) {}
