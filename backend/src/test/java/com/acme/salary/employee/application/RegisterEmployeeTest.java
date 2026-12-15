package com.acme.salary.employee.application;

import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import com.acme.salary.employee.application.RegisterEmployee.Registration;
import com.acme.salary.employee.domain.Employee;
import com.acme.salary.employee.persistence.DepartmentRepository;
import com.acme.salary.employee.persistence.EmployeeEntity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
import org.mockito.ArgumentCaptor;
import com.acme.salary.employee.persistence.SalaryHistoryRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.ArgumentMatchers.any;
import org.springframework.test.util.ReflectionTestUtils;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class RegisterEmployeeTest {

    private static final Instant NOW = Instant.parse("2026-01-02T03:04:05Z");
    private final EntityManager entityManager = mock(EntityManager.class);
    private final DepartmentRepository departments = mock(DepartmentRepository.class);
    private final SalaryHistoryRepository history = mock(SalaryHistoryRepository.class);
    private final RegisterEmployee useCase =
            new RegisterEmployee(entityManager, departments, history, Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void normalizesCodeAndWritesOpeningSalaryAsTheAuthenticatedActor() {
        doAnswer(call -> {
            ReflectionTestUtils.invokeMethod((Object) call.getArgument(0), "initializeVersion");
            return null;
        }).when(entityManager).persist(any(EmployeeEntity.class));
        when(departments.existsByCode("ENG")).thenReturn(true);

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
        var order = inOrder(entityManager, history);
        var persisted = ArgumentCaptor.forClass(EmployeeEntity.class);
        order.verify(entityManager).persist(persisted.capture());
        assertThat(persisted.getValue().toDomain()).isEqualTo(employee);
        order.verify(entityManager).flush();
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
        verifyNoInteractions(entityManager, history);
    }

    @ParameterizedTest
    @CsvSource({
            "19, CHECK constraint failed: annual_salary_minor",
            "19, UNIQUE constraint failed: employee.id",
            "5, database is locked",
            "19, UNIQUE constraint failed: employee.employee_code_extra"
    })
    void propagatesUnrelatedDatabaseFailures(int code, String message) {
        when(departments.existsByCode("ENG")).thenReturn(true);
        var failure = new PersistenceException(new SQLException("(" + message + ")", "", code));
        doThrow(failure).when(entityManager).flush();
        assertThatThrownBy(() -> useCase.register(
                new Registration("EMP-FAIL", "Employee", "IN", "ENG", "INR", "10.00"), "hr1"))
                .isSameAs(failure);
        verifyNoInteractions(history);
    }

    @Test
    void doesNotAppendHistoryForADuplicateCode() {
        when(departments.existsByCode("OPS")).thenReturn(true);
        doThrow(new PersistenceException(new SQLException(
                "[SQLITE_CONSTRAINT_UNIQUE] (UNIQUE constraint failed: employee.employee_code)", "", 19)))
                .when(entityManager).flush();

        assertThatThrownBy(() -> useCase.register(
                new Registration("EMP-1", "Employee", "IN", "OPS", "INR", "10.00"), "hr1"))
                .isInstanceOf(DuplicateEmployeeCodeException.class);
        verifyNoInteractions(history);
    }
}
