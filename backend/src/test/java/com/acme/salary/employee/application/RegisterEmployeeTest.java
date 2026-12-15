package com.acme.salary.employee.application;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import com.acme.salary.employee.application.RegisterEmployee.Registration;
import com.acme.salary.employee.domain.Employee;
import com.acme.salary.employee.persistence.DepartmentRepository;
import com.acme.salary.employee.persistence.EmployeeRepository;
import com.acme.salary.employee.persistence.SalaryHistoryRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class RegisterEmployeeTest {

    private static final Instant NOW = Instant.parse("2026-01-02T03:04:05Z");
    private final EmployeeRepository employees = mock(EmployeeRepository.class);
    private final DepartmentRepository departments = mock(DepartmentRepository.class);
    private final SalaryHistoryRepository history = mock(SalaryHistoryRepository.class);
    private final RegisterEmployee useCase =
            new RegisterEmployee(employees, departments, history, Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void normalizesCodeAndWritesOpeningSalaryAsTheAuthenticatedActor() {
        when(departments.existsByCode("ENG")).thenReturn(true);
        when(employees.insert(any(Employee.class))).thenReturn(true);

        var employee = useCase.register(
                new Registration("  emp-00001  ", "  山田 花子  ", "US", "ENG", "INR", "1200000.00"), "hr2");

        assertThat(employee.id()).isNotNull();
        assertThat(employee.employeeCode()).isEqualTo("EMP-00001");
        assertThat(employee.displayName()).isEqualTo("山田 花子");
        assertThat(employee.country()).isEqualTo("US");
        assertThat(employee.salary().currency()).isEqualTo("INR");
        assertThat(employee.salary().minorUnits()).isEqualTo(120_000_000);
        assertThat(employee.version()).isEqualTo(1);
        assertThat(employee.createdAt()).isEqualTo(NOW);
        assertThat(employee.updatedAt()).isEqualTo(NOW);
        var order = inOrder(employees, history);
        order.verify(employees).insert(employee);
        order.verify(history).insertOpeningSalary(employee, "hr2", "Starting salary");
    }

    @ParameterizedTest
    @CsvSource({
            "bad_code, Name, IN, ENG, INR, 10.00, employeeCode",
            "EMP-1, '', IN, ENG, INR, 10.00, displayName",
            "EMP-1, Name, ZZ, ENG, INR, 10.00, country",
            "EMP-1, Name, IN, MISSING, INR, 10.00, department",
            "EMP-1, Name, IN, ENG, EUR, 10.00, currency",
            "EMP-1, Name, IN, ENG, INR, 1.234, annualAmount"
    })
    void validatesFieldsBeforeWriting(
            String code, String name, String country, String department, String currency, String amount, String field) {
        when(departments.existsByCode("ENG")).thenReturn(true);

        assertThatThrownBy(() -> useCase.register(new Registration(code, name, country, department, currency, amount),
                "hr1"))
                .isInstanceOfSatisfying(EmployeeValidationException.class,
                        ex -> assertThat(ex.fieldErrors()).containsOnlyKeys(field));
        verifyNoInteractions(employees, history);
    }

    @Test
    void doesNotAppendHistoryForADuplicateCode() {
        when(departments.existsByCode("OPS")).thenReturn(true);
        when(employees.insert(any(Employee.class))).thenReturn(false);

        assertThatThrownBy(() -> useCase.register(
                new Registration("EMP-1", "Employee", "IN", "OPS", "INR", "10.00"), "hr1"))
                .isInstanceOf(DuplicateEmployeeCodeException.class);
        verifyNoInteractions(history);
    }
}
