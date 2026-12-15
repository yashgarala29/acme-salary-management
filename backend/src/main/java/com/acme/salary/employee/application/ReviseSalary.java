package com.acme.salary.employee.application;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import com.acme.salary.employee.domain.AnnualSalary;
import com.acme.salary.employee.domain.Employee;
import com.acme.salary.employee.persistence.EmployeeEntity;
import com.acme.salary.employee.persistence.EmployeeRepository;
import com.acme.salary.employee.persistence.SalaryHistoryRepository;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReviseSalary {

    private static final int MAX_REASON_LENGTH = 240;

    private final EmployeeRepository employees;
    private final SalaryHistoryRepository history;
    private final Clock clock;

    public ReviseSalary(EmployeeRepository employees, SalaryHistoryRepository history, Clock clock) {
        this.employees = employees;
        this.history = history;
        this.clock = clock;
    }

    @Transactional
    public Employee revise(Command command, String actor) {
        String reason = validateAndTrimReason(command);
        EmployeeEntity entity = employees.findById(command.employeeId()).orElseThrow(EmployeeNotFoundException::new);
        Employee current = entity.toDomain();
        if (current.version() != command.expectedVersion()) {
            throw new StaleEmployeeVersionException();
        }

        AnnualSalary previous = current.salary();
        AnnualSalary proposed;
        try {
            proposed = AnnualSalary.parse(command.annualAmount(), previous.currency());
        } catch (IllegalArgumentException ex) {
            throw new EmployeeValidationException(Map.of("annualAmount", ex.getMessage()));
        }
        if (proposed.equals(previous)) {
            throw new EmployeeValidationException(Map.of("annualAmount", "Annual salary must differ from current pay"));
        }

        entity.reviseSalary(proposed, clock.instant());
        try {
            employees.flush();
        } catch (ObjectOptimisticLockingFailureException ex) {
            if (EmployeeEntity.class.getName().equals(ex.getPersistentClassName())
                    && command.employeeId().equals(ex.getIdentifier())) {
                throw new StaleEmployeeVersionException();
            }
            throw ex;
        }
        Employee revised = entity.toDomain();
        history.insertRevision(revised, previous, actor, reason);
        return revised;
    }

    private static String validateAndTrimReason(Command command) {
        var errors = new LinkedHashMap<String, String>();
        if (command.expectedVersion() == null || command.expectedVersion() <= 0) {
            errors.put("expectedVersion", "Expected version must be a positive integer");
        }
        String reason = command.reason() == null ? "" : stripWhitespace(command.reason());
        if (reason.isEmpty() || reason.codePointCount(0, reason.length()) > MAX_REASON_LENGTH || reason.indexOf(0) >= 0) {
            errors.put("reason", "Reason must contain 1 to 240 characters without null characters");
        }
        if (!errors.isEmpty()) {
            throw new EmployeeValidationException(errors);
        }
        return reason;
    }

    private static String stripWhitespace(String reason) {
        int start = 0;
        int end = reason.length();
        while (start < end && isWhitespace(reason.codePointAt(start))) {
            start += Character.charCount(reason.codePointAt(start));
        }
        while (end > start && isWhitespace(reason.codePointBefore(end))) {
            end -= Character.charCount(reason.codePointBefore(end));
        }
        return reason.substring(start, end);
    }

    private static boolean isWhitespace(int codePoint) {
        return Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint) || codePoint == 0x85;
    }

    public record Command(UUID employeeId, String annualAmount, String reason, Integer expectedVersion) {}
}
