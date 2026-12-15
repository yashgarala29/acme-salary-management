package com.acme.salary.employee.domain;

import java.math.BigDecimal;
import java.util.Set;
import java.util.regex.Pattern;

public record AnnualSalary(long minorUnits, String currency) {

    private static final Set<String> SUPPORTED_CURRENCIES = Set.of("INR", "USD", "GBP");
    private static final Pattern DECIMAL_AMOUNT = Pattern.compile("[0-9]{1,14}(\\.[0-9]{1,2})?");
    private static final long MAX_MINOR_UNITS = 9_999_999_999_999_999L;

    public AnnualSalary {
        if (!supportsCurrency(currency)) {
            throw new IllegalArgumentException("Currency must be INR, USD, or GBP");
        }
        validateMinorUnits(minorUnits);
    }

    public static boolean supportsCurrency(String currency) {
        return currency != null && SUPPORTED_CURRENCIES.contains(currency);
    }

    public static AnnualSalary parse(String amount, String currency) {
        return fromMinorUnits(parseMinorUnits(amount), currency);
    }

    public static long parseMinorUnits(String amount) {
        if (amount == null || amount.isBlank()) {
            throw new IllegalArgumentException("Annual salary is required");
        }
        if (!DECIMAL_AMOUNT.matcher(amount).matches()) {
            throw new IllegalArgumentException(
                    "Use a decimal amount with up to 14 integer digits and two fractional digits");
        }
        long minorUnits = new BigDecimal(amount).movePointRight(2).longValueExact();
        validateMinorUnits(minorUnits);
        return minorUnits;
    }

    public static AnnualSalary fromMinorUnits(long minorUnits, String currency) {
        return new AnnualSalary(minorUnits, currency);
    }

    public String amount() {
        return decimalAmount().toPlainString();
    }

    BigDecimal decimalAmount() {
        return BigDecimal.valueOf(minorUnits, 2);
    }

    private static void validateMinorUnits(long minorUnits) {
        if (minorUnits < 1 || minorUnits > MAX_MINOR_UNITS) {
            throw new IllegalArgumentException("Annual salary must be between 0.01 and 99999999999999.99");
        }
    }
}
