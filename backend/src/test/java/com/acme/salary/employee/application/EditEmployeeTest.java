package com.acme.salary.employee.application;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import com.acme.salary.employee.domain.AnnualSalary;
import com.acme.salary.employee.domain.Employee;
import com.acme.salary.employee.persistence.DepartmentRepository;
import com.acme.salary.employee.persistence.EmployeeEntity;
import com.acme.salary.employee.persistence.EmployeeRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class EditEmployeeTest {
    private static final UUID ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final Instant CREATED = Instant.parse("2026-01-01T00:00:00Z");
    private static final Instant NOW = Instant.parse("2026-01-02T03:04:05.123456789Z");
    private static final Employee CURRENT = new Employee(ID, "EMP-1", "Employee", "IN", "ENG",
            AnnualSalary.parse("99999999999999.99", "INR"), 1, CREATED, CREATED);
    private final EmployeeRepository employees = mock(EmployeeRepository.class);
    private final DepartmentRepository departments = mock(DepartmentRepository.class);
    private final EditEmployee service = new EditEmployee(employees, departments, Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void editsProfileWithOneTimestampAndHibernateVersionWhilePreservingExactPayAndIdentity() {
        var entity = existingEmployee();
        when(departments.existsByCode("OPS")).thenReturn(true);
        doAnswer(call -> {
            ReflectionTestUtils.setField(entity, "version", 2);
            return null;
        }).when(employees).flush();

        var result = service.edit(new EditEmployee.Command(ID, "  New name  ", "US", "OPS", 1));
        assertThat(result).isEqualTo(new Employee(ID, "EMP-1", "New name", "US", "OPS",
                CURRENT.salary(), 2, CREATED, NOW));
        verify(employees).flush();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(ints = {0, -1})
    void rejectsMissingOrInvalidVersionBeforeReading(Integer version) {
        assertThatThrownBy(() -> service.edit(new EditEmployee.Command(ID, "Name", "US", "OPS", version)))
                .isInstanceOf(EmployeeValidationException.class);
        verifyNoInteractions(employees, departments);
    }

    @ParameterizedTest
    @CsvSource(value = {
            "<null>|US|OPS|displayName", "''|US|OPS|displayName",
            "Name|ZZ|OPS|country", "Name|us|OPS|country",
            "Name|US|UNKNOWN|department", "Name|US|ops|department",
            "Name|US|' OPS '|department", "Name|US|<null>|department"
    }, delimiter = '|', nullValues = "<null>")
    void rejectsInvalidProfileFieldsWithoutWriting(String name, String country, String department, String field) {
        existingEmployee();
        when(departments.existsByCode("OPS")).thenReturn(true);
        assertThatThrownBy(() -> service.edit(new EditEmployee.Command(ID, name, country, department, 1)))
                .isInstanceOfSatisfying(EmployeeValidationException.class,
                        error -> assertThat(error.fieldErrors()).containsOnlyKeys(field));
        verify(employees, never()).flush();
    }

    @Test
    void sharesUnicodeNameAndNullCharacterValidationWithRegistration() {
        existingEmployee();
        when(departments.existsByCode("ENG")).thenReturn(true);
        String unicode = "𠮷".repeat(100);
        assertThat(service.edit(new EditEmployee.Command(ID, unicode, "IN", "ENG", 1)).displayName()).isEqualTo(unicode);
        for (String invalid : new String[]{unicode + "a", "Name\0bad"}) {
            assertThatThrownBy(() -> service.edit(new EditEmployee.Command(ID, invalid, "IN", "ENG", 1)))
                    .isInstanceOf(EmployeeValidationException.class);
        }
    }

    @Test
    void unchangedNormalizedProfileDoesNotAdvanceVersionOrTimestamp() {
        existingEmployee();
        when(departments.existsByCode("ENG")).thenReturn(true);
        assertThat(service.edit(new EditEmployee.Command(ID, " Employee ", "IN", "ENG", 1))).isEqualTo(CURRENT);
        verify(employees, never()).flush();
    }

    @Test
    void staleVersionTakesPrecedenceOverUnchangedOrInvalidProfile() {
        existingEmployee();
        assertThatThrownBy(() -> service.edit(new EditEmployee.Command(ID, "", "ZZ", "UNKNOWN", 2)))
                .isInstanceOf(StaleEmployeeVersionException.class);
        verifyNoInteractions(departments);
        verify(employees, never()).flush();
    }

    @Test
    void distinguishesMissingEmployees() {
        assertThatThrownBy(() -> service.edit(new EditEmployee.Command(ID, "Name", "US", "OPS", 1)))
                .isInstanceOf(EmployeeNotFoundException.class);
    }

    @Test
    void translatesOnlyTargetEmployeeOptimisticFailuresAndPropagatesOtherDatabaseErrors() {
        when(departments.existsByCode("OPS")).thenReturn(true);
        existingEmployee();
        doThrow(new ObjectOptimisticLockingFailureException(EmployeeEntity.class, ID)).when(employees).flush();
        assertThatThrownBy(() -> service.edit(new EditEmployee.Command(ID, "Name", "US", "OPS", 1)))
                .isInstanceOf(StaleEmployeeVersionException.class);

        for (RuntimeException failure : new RuntimeException[]{
                new ObjectOptimisticLockingFailureException(String.class, ID),
                new ObjectOptimisticLockingFailureException(EmployeeEntity.class, UUID.randomUUID()),
                new DataAccessResourceFailureException("unavailable")}) {
            existingEmployee();
            doThrow(failure).when(employees).flush();
            assertThatThrownBy(() -> service.edit(new EditEmployee.Command(ID, "Name", "US", "OPS", 1)))
                    .isSameAs(failure);
        }
    }

    private EmployeeEntity existingEmployee() {
        var entity = new EmployeeEntity(CURRENT);
        when(employees.findById(ID)).thenReturn(Optional.of(entity));
        return entity;
    }
}
