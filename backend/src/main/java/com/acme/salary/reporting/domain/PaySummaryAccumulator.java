package com.acme.salary.reporting.domain;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class PaySummaryAccumulator {

    private final Map<String, Totals> currencies = new HashMap<>();

    public void add(String currency, long salaryMinorUnits) {
        Objects.requireNonNull(currency, "Currency is required");
        if (salaryMinorUnits <= 0) {
            throw new IllegalArgumentException("Salary must be positive");
        }
        currencies.computeIfAbsent(currency, ignored -> new Totals()).add(salaryMinorUnits);
    }

    public List<PaySummary> summaries() {
        return currencies.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(entry -> entry.getValue().summary(entry.getKey()))
                .toList();
    }

    private static final class Totals {
        private long count;
        private BigInteger totalMinorUnits = BigInteger.ZERO;
        private long minimum = Long.MAX_VALUE;
        private long maximum;

        void add(long amount) {
            count = Math.incrementExact(count);
            totalMinorUnits = totalMinorUnits.add(BigInteger.valueOf(amount));
            minimum = Math.min(minimum, amount);
            maximum = Math.max(maximum, amount);
        }

        PaySummary summary(String currency) {
            BigDecimal total = new BigDecimal(totalMinorUnits, 2);
            BigDecimal average = total.divide(BigDecimal.valueOf(count), 2, RoundingMode.HALF_UP);
            return new PaySummary(currency, count, total, BigDecimal.valueOf(minimum, 2),
                    average, BigDecimal.valueOf(maximum, 2));
        }
    }
}
