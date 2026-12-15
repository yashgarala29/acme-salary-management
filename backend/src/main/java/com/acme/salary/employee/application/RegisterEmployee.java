package com.acme.salary.employee.application;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import com.acme.salary.employee.domain.AnnualSalary;
import com.acme.salary.employee.domain.Employee;
import com.acme.salary.employee.persistence.DepartmentRepository;
import com.acme.salary.employee.persistence.EmployeeRepository;
import com.acme.salary.employee.persistence.SalaryHistoryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RegisterEmployee {

    private static final Set<String> SUPPORTED_COUNTRIES = Set.of("IN", "US", "GB");
    private static final Pattern EMPLOYEE_CODE = Pattern.compile("[A-Z0-9-]{1,20}");

    private final EmployeeRepository employees;
    private final DepartmentRepository departments;
    private final SalaryHistoryRepository history;
    private final Clock clock;

    public RegisterEmployee(
            EmployeeRepository employees, DepartmentRepository departments,
            SalaryHistoryRepository history, Clock clock) {
        this.employees = employees;
        this.departments = departments;
        this.history = history;
        this.clock = clock;
    }

    @Transactional
    public Employee register(Registration request, String actor) {
        var errors = new LinkedHashMap<String, String>();
        String employeeCode = strip(request.employeeCode()).toUpperCase(Locale.ROOT);
        if (!EMPLOYEE_CODE.matcher(employeeCode).matches()) {
            errors.put("employeeCode", "Enter 1 to 20 letters A-Z, digits, or hyphens");
        }

        String displayName = strip(request.displayName());
        if (displayName.isBlank() || displayName.codePointCount(0, displayName.length()) > 100
                || displayName.indexOf(0) >= 0) {
            errors.put("displayName", "Enter a name of 1 to 100 characters");
        }
        if (request.country() == null || !SUPPORTED_COUNTRIES.contains(request.country())) {
            errors.put("country", "Country must be IN, US, or GB");
        }
        if (request.department() == null || request.department().isBlank()
                || !departments.existsByCode(request.department())) {
            errors.put("department", "Choose an existing department");
        }

        if (!AnnualSalary.supportsCurrency(request.currency())) {
            errors.put("currency", "Currency must be INR, USD, or GBP");
        }
        long salaryMinorUnits = 0;
        try {
            salaryMinorUnits = AnnualSalary.parseMinorUnits(request.annualAmount());
        } catch (IllegalArgumentException ex) {
            errors.put("annualAmount", ex.getMessage());
        }
        if (!errors.isEmpty()) {
            throw new EmployeeValidationException(errors);
        }

        Instant now = clock.instant();
        var salary = AnnualSalary.fromMinorUnits(salaryMinorUnits, request.currency());
        var employee = new Employee(UUID.randomUUID(), employeeCode, displayName, request.country(),
                request.department(), salary, 1, now, now);
        if (!employees.insert(employee)) {
            throw new DuplicateEmployeeCodeException();
        }
        history.insertOpeningSalary(employee, actor, "Starting salary");
        return employee;
    }

    private static String strip(String field) {
        return field == null ? "" : field.strip();
    }

    public record Registration(
            String employeeCode,
            String displayName,
            String country,
            String department,
            String currency,
            String annualAmount) {}
}
