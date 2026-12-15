package com.acme.salary.employee.application;

import java.util.LinkedHashMap;
import java.util.Map;

import com.acme.salary.employee.application.EmployeeSearchCriteria.Direction;
import com.acme.salary.employee.application.EmployeeSearchCriteria.Sort;
import com.acme.salary.employee.domain.AnnualSalary;
import com.acme.salary.employee.domain.Employee;
import com.acme.salary.employee.persistence.DepartmentRepository;
import com.acme.salary.employee.persistence.EmployeeSearchRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SearchEmployees {

    private static final int DEFAULT_SIZE = 25;
    private static final int MAX_SIZE = 100;
    private static final int MAX_QUERY_LENGTH = 100;

    private final EmployeeSearchRepository employees;
    private final DepartmentRepository departments;

    public SearchEmployees(EmployeeSearchRepository employees, DepartmentRepository departments) {
        this.employees = employees;
        this.departments = departments;
    }

    @Transactional(readOnly = true)
    public EmployeeSearchPage search(Request request) {
        var errors = new LinkedHashMap<String, String>();
        String query = normalizeQuery(request.q(), errors);
        if (request.country() != null && !Employee.supportsCountry(request.country())) {
            errors.put("country", "Country must be IN, US, or GB");
        }
        if (request.currency() != null && !AnnualSalary.supportsCurrency(request.currency())) {
            errors.put("currency", "Currency must be INR, USD, or GBP");
        }

        Long minimum = parseSalary(request.minSalary(), "minSalary", errors);
        Long maximum = parseSalary(request.maxSalary(), "maxSalary", errors);
        if (request.currency() == null && (request.minSalary() != null || request.maxSalary() != null)) {
            errors.put("currency", "Currency is required for salary filters");
        }
        if (minimum != null && maximum != null && minimum > maximum) {
            errors.put("maxSalary", "Maximum salary must be at least the minimum salary");
        }

        int page = parseInteger(request.page(), "page", 0, 0, Integer.MAX_VALUE, errors);
        int size = parseInteger(request.size(), "size", DEFAULT_SIZE, 1, MAX_SIZE, errors);
        Sort sort = request.sort() == null ? Sort.EMPLOYEE_CODE : Sort.fromApiName(request.sort());
        if (sort == null) {
            errors.put("sort", "Unsupported employee sort field");
        } else if (sort == Sort.ANNUAL_AMOUNT && request.currency() == null) {
            errors.put("sort", "Currency is required to sort by annualAmount");
        }
        Direction direction = parseDirection(request.direction(), errors);
        if (request.department() != null
                && (request.department().isBlank() || !departments.existsByCode(request.department()))) {
            errors.put("department", "Choose an existing department");
        }
        if (!errors.isEmpty()) {
            throw new EmployeeValidationException(errors);
        }

        var criteria = new EmployeeSearchCriteria(query, request.country(), request.department(), request.currency(),
                minimum, maximum, page, size, sort, direction);
        return employees.search(criteria);
    }

    private static String normalizeQuery(String value, Map<String, String> errors) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String query = value.strip();
        if (query.codePointCount(0, query.length()) > MAX_QUERY_LENGTH || query.indexOf(0) >= 0) {
            errors.put("q", "Search must contain at most 100 characters and no null character");
        }
        return query;
    }

    private static Long parseSalary(String value, String field, Map<String, String> errors) {
        if (value == null) {
            return null;
        }
        try {
            return AnnualSalary.parseMinorUnits(value);
        } catch (IllegalArgumentException ex) {
            errors.put(field, ex.getMessage());
            return null;
        }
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

    private static Direction parseDirection(String value, Map<String, String> errors) {
        if (value == null) {
            return Direction.ASC;
        }
        try {
            return Direction.valueOf(value);
        } catch (IllegalArgumentException ex) {
            errors.put("direction", "Direction must be ASC or DESC");
            return Direction.ASC;
        }
    }

    public record Request(
            String q,
            String country,
            String department,
            String currency,
            String minSalary,
            String maxSalary,
            String page,
            String size,
            String sort,
            String direction) {}
}
