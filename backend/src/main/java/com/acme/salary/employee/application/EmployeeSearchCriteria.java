package com.acme.salary.employee.application;

import java.util.Arrays;

public record EmployeeSearchCriteria(
        String search,
        String country,
        String department,
        String currency,
        Long minSalaryMinor,
        Long maxSalaryMinor,
        int page,
        int size,
        Sort sort,
        Direction direction) {

    public long offset() {
        return (long) page * size;
    }

    public enum Sort {
        EMPLOYEE_CODE("employeeCode"),
        DISPLAY_NAME("displayName"),
        COUNTRY("country"),
        DEPARTMENT("department"),
        ANNUAL_AMOUNT("annualAmount"),
        CREATED_AT("createdAt"),
        UPDATED_AT("updatedAt");

        private final String apiName;

        Sort(String apiName) {
            this.apiName = apiName;
        }

        static Sort fromApiName(String name) {
            return Arrays.stream(values())
                    .filter(sort -> sort.apiName.equals(name))
                    .findFirst()
                    .orElse(null);
        }
    }

    public enum Direction {
        ASC, DESC
    }
}
