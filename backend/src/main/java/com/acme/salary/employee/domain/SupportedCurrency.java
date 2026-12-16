package com.acme.salary.employee.domain;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

public enum SupportedCurrency {

    GBP("British Pound"),
    INR("Indian Rupee"),
    USD("US Dollar");

    private static final Set<String> CODES = Arrays.stream(values())
            .map(SupportedCurrency::name)
            .collect(Collectors.toUnmodifiableSet());

    private final String label;

    SupportedCurrency(String label) {
        this.label = label;
    }

    public String code() {
        return name();
    }

    public String label() {
        return label;
    }

    public static boolean supports(String code) {
        return code != null && CODES.contains(code);
    }
}
