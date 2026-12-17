package com.acme.salary.employee.application;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import com.acme.salary.employee.domain.Employee;
import com.acme.salary.employee.persistence.DepartmentRepository;
import com.acme.salary.employee.persistence.EmployeeEntity;
import com.acme.salary.employee.persistence.EmployeeRepository;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EditEmployee {

    private final EmployeeRepository employees;
    private final DepartmentRepository departments;
    private final Clock clock;

    public EditEmployee(EmployeeRepository employees, DepartmentRepository departments, Clock clock) {
        this.employees = employees;
        this.departments = departments;
        this.clock = clock;
    }

    @Transactional
    public Employee edit(Command command) {
        if (command.expectedVersion() == null || command.expectedVersion() <= 0) {
            throw new EmployeeValidationException(Map.of("expectedVersion", "Expected version must be a positive integer"));
        }
        EmployeeEntity entity = employees.findById(command.employeeId()).orElseThrow(EmployeeNotFoundException::new);
        Employee current = entity.toDomain();
        if (current.version() != command.expectedVersion()) {
            throw new StaleEmployeeVersionException();
        }

        var errors = new LinkedHashMap<String, String>();
        String name = command.displayName() == null ? "" : command.displayName().strip();
        if (!Employee.isValidDisplayName(name)) {
            errors.put("displayName", "Enter a name of 1 to 100 characters");
        }
        if (!Employee.supportsCountry(command.country())) {
            errors.put("country", "Country must be IN, US, or GB");
        }
        if (command.department() == null || command.department().isBlank()
                || !departments.existsByCode(command.department())) {
            errors.put("department", "Choose an existing department");
        }
        if (!errors.isEmpty()) {
            throw new EmployeeValidationException(errors);
        }
        if (name.equals(current.displayName()) && command.country().equals(current.country())
                && command.department().equals(current.department())) {
            return current;
        }

        entity.editProfile(name, command.country(), command.department(), clock.instant());
        try {
            employees.flush();
        } catch (ObjectOptimisticLockingFailureException ex) {
            if (EmployeeEntity.class.getName().equals(ex.getPersistentClassName())
                    && command.employeeId().equals(ex.getIdentifier())) {
                throw new StaleEmployeeVersionException();
            }
            throw ex;
        }
        return entity.toDomain();
    }

    public record Command(UUID employeeId, String displayName, String country, String department,
                          Integer expectedVersion) {}
}
