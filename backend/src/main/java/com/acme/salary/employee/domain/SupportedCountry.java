package com.acme.salary.employee.domain;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

public enum SupportedCountry {

    GB("United Kingdom"),
    IN("India"),
    US("United States");

    private static final Set<String> CODES = Arrays.stream(values())
            .map(SupportedCountry::name)
            .collect(Collectors.toUnmodifiableSet());

    private final String label;

    SupportedCountry(String label) {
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
