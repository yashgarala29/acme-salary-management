package com.acme.salary.employee.application;

import java.util.Map;

public record PageRequest(int page, int size) {

    private static final int DEFAULT_SIZE = 25;
    private static final int MAX_SIZE = 100;

    static PageRequest parse(String page, String size, Map<String, String> errors) {
        return new PageRequest(
                parseInteger(page, "page", 0, 0, Integer.MAX_VALUE, errors),
                parseInteger(size, "size", DEFAULT_SIZE, 1, MAX_SIZE, errors));
    }

    public long offset() {
        return (long) page * size;
    }

    private static int parseInteger(
            String value, String field, int defaultValue, int minimum, int maximum, Map<String, String> errors) {
        if (value == null) {
            return defaultValue;
        }
        try {
            int result = Integer.parseInt(value);
            if (result >= minimum && result <= maximum) {
                return result;
            }
        } catch (NumberFormatException ignored) {
            // Report format and range failures in the same field.
        }
        errors.put(field, "Enter an integer between " + minimum + " and " + maximum);
        return defaultValue;
    }
}
