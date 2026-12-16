package com.acme.salary.employee.application;

import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

import com.acme.salary.employee.domain.AnnualSalary;
import com.acme.salary.employee.domain.Employee;
import com.acme.salary.employee.domain.SalaryChange;
import com.acme.salary.employee.persistence.DepartmentRepository;
import com.acme.salary.employee.persistence.EmployeeEntity;
import com.acme.salary.employee.persistence.SalaryHistoryRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RegisterEmployee {

    private static final Pattern EMPLOYEE_CODE = Pattern.compile("[A-Z0-9-]{1,20}");

    private final EntityManager entityManager;
    private final DepartmentRepository departments;
    private final SalaryHistoryRepository history;
    private final Clock clock;

    public RegisterEmployee(
            EntityManager entityManager, DepartmentRepository departments,
            SalaryHistoryRepository history, Clock clock) {
        this.entityManager = entityManager;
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
        if (!Employee.supportsCountry(request.country())) {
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
        try {
            entityManager.persist(EmployeeEntity.forRegistration(employee));
            entityManager.flush();
        } catch (PersistenceException ex) {
            if (isDuplicateEmployeeCode(ex)) {
                throw new DuplicateEmployeeCodeException();
            }
            throw ex;
        }
        history.insertOpeningSalary(employee, actor, SalaryChange.STARTING_SALARY_REASON);
        return employee;
    }

    private static boolean isDuplicateEmployeeCode(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql
                    && (sql.getErrorCode() == 19 || sql.getErrorCode() == 2067)
                    && sql.getMessage() != null
                    && sql.getMessage().endsWith("(UNIQUE constraint failed: employee.employee_code)")) {
                return true;
            }
        }
        return false;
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
