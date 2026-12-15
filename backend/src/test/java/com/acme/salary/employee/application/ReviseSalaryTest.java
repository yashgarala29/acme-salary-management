package com.acme.salary.employee.application;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import com.acme.salary.employee.application.ReviseSalary.Command;
import com.acme.salary.employee.domain.AnnualSalary;
import com.acme.salary.employee.domain.Employee;
import com.acme.salary.employee.persistence.EmployeeEntity;
import com.acme.salary.employee.persistence.EmployeeRepository;
import com.acme.salary.employee.persistence.SalaryHistoryRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class ReviseSalaryTest {

    private static final UUID ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final Instant CREATED_AT = Instant.parse("2026-01-01T00:00:00Z");
    private static final Instant NOW = Instant.parse("2026-01-02T03:04:05Z");
    private static final String ACTOR = "hr2";
    private static final String REASON = "Annual  review";
    private static final Employee CURRENT = new Employee(ID, "EMP-00001", "Yash Garala", "IN", "ENG",
            AnnualSalary.parse("600000", "GBP"), 4, CREATED_AT, CREATED_AT);

    private final EmployeeRepository employees = mock(EmployeeRepository.class);
    private final SalaryHistoryRepository history = mock(SalaryHistoryRepository.class);
    private final ReviseSalary useCase = new ReviseSalary(employees, history, Clock.fixed(NOW, ZoneOffset.UTC));

    @ParameterizedTest
    @CsvSource({
            "720000.00, 72000000",
            "590000.01, 59000001",
            "0.01, 1",
            "99999999999999.99, 9999999999999999"
    })
    void writesExactRevisionAndHistoryUsingTheCurrentCurrencyAndOneTimestamp(String amount, long minorUnits) {
        var entity = new EmployeeEntity(CURRENT);
        when(employees.findById(ID)).thenReturn(Optional.of(entity));
        doAnswer(call -> {
            ReflectionTestUtils.setField(entity, "version", 5);
            return null;
        }).when(employees).flush();

        Employee result = revise(amount, "  \t\u00a0" + REASON + " \n", 4);

        assertThat(result).isEqualTo(new Employee(ID, CURRENT.employeeCode(), CURRENT.displayName(), CURRENT.country(),
                CURRENT.department(), AnnualSalary.fromMinorUnits(minorUnits, "GBP"), 5, CREATED_AT, NOW));
        var order = inOrder(employees, history);
        order.verify(employees).findById(ID);
        order.verify(employees).flush();
        order.verify(history).insertRevision(result, CURRENT.salary(), ACTOR, REASON);
        order.verifyNoMoreInteractions();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"0", "-1.00", "1.001", "600000.00", "600000"})
    void rejectsInvalidOrNumericallyUnchangedPayBeforeWriting(String amount) {
        when(employees.findById(ID)).thenReturn(Optional.of(new EmployeeEntity(CURRENT)));

        assertThatThrownBy(() -> revise(amount, REASON, 4))
                .isInstanceOfSatisfying(EmployeeValidationException.class,
                        ex -> assertThat(ex.fieldErrors()).containsOnlyKeys("annualAmount"));
        var order = inOrder(employees);
        order.verify(employees).findById(ID);
        verifyNoMoreInteractions(employees);
        verifyNoInteractions(history);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" \t\n ", "\u00a0", "Invalid\0reason"})
    void rejectsMissingBlankOrNullCharacterInReasonBeforeReading(String reason) {
        assertInvalidReason(reason);
    }

    @Test
    void rejectsReasonLongerThanTwoHundredFortyCharacters() {
        assertInvalidReason("a".repeat(241));
    }

    @Test
    void acceptsAReasonWithExactlyTwoHundredFortyUnicodeCodePoints() {
        String reason = "𠮷".repeat(240);
        var entity = new EmployeeEntity(CURRENT);
        when(employees.findById(ID)).thenReturn(Optional.of(entity));
        doAnswer(call -> {
            ReflectionTestUtils.setField(entity, "version", 5);
            return null;
        }).when(employees).flush();

        Employee updated = revise("720000", reason, 4);

        verify(history).insertRevision(updated, CURRENT.salary(), ACTOR, reason);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(ints = {0, -1})
    void rejectsMissingOrNonPositiveVersionBeforeReading(Integer version) {
        assertThatThrownBy(() -> revise("720000", REASON, version))
                .isInstanceOfSatisfying(EmployeeValidationException.class,
                        ex -> assertThat(ex.fieldErrors()).containsOnlyKeys("expectedVersion"));
        verifyNoInteractions(employees, history);
    }

    @Test
    void reportsMissingEmployee() {
        when(employees.findById(ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> revise("720000", REASON, 4)).isInstanceOf(EmployeeNotFoundException.class);
        verifyNoInteractions(history);
    }

    @ParameterizedTest
    @ValueSource(strings = {"600000.00", "720000.00"})
    void rejectsStaleVersionBeforeComparingAmounts(String amount) {
        when(employees.findById(ID)).thenReturn(Optional.of(new EmployeeEntity(CURRENT)));

        assertThatThrownBy(() -> revise(amount, REASON, 3)).isInstanceOf(StaleEmployeeVersionException.class);
        var order = inOrder(employees);
        order.verify(employees).findById(ID);
        verifyNoMoreInteractions(employees);
        verifyNoInteractions(history);
    }

    @Test
    void mapsEmployeeOptimisticLockFailureToAConflictWithoutWritingHistory() {
        when(employees.findById(ID)).thenReturn(Optional.of(new EmployeeEntity(CURRENT)));
        doThrow(new ObjectOptimisticLockingFailureException(EmployeeEntity.class, ID)).when(employees).flush();

        assertThatThrownBy(() -> revise("720000", REASON, 4)).isInstanceOf(StaleEmployeeVersionException.class);
        verifyNoInteractions(history);
    }

    @Test
    void propagatesOptimisticFailureForAnotherEntityWithoutMisclassifyingIt() {
        when(employees.findById(ID)).thenReturn(Optional.of(new EmployeeEntity(CURRENT)));
        var failure = new ObjectOptimisticLockingFailureException(String.class, ID);
        doThrow(failure).when(employees).flush();
        assertThatThrownBy(() -> revise("720000", REASON, 4)).isSameAs(failure);
        verifyNoInteractions(history);
    }

    @Test
    void propagatesDatabaseFailureWithoutWritingHistoryOrReportingAConflict() {
        var unavailable = new DataAccessResourceFailureException("database unavailable");
        when(employees.findById(ID)).thenReturn(Optional.of(new EmployeeEntity(CURRENT)));
        doThrow(unavailable).when(employees).flush();

        assertThatThrownBy(() -> revise("720000", REASON, 4)).isSameAs(unavailable);
        verifyNoInteractions(history);
    }

    private Employee revise(String amount, String reason, Integer version) {
        return useCase.revise(new Command(ID, amount, reason, version), ACTOR);
    }

    private void assertInvalidReason(String reason) {
        assertThatThrownBy(() -> revise("720000", reason, 4))
                .isInstanceOfSatisfying(EmployeeValidationException.class,
                        ex -> assertThat(ex.fieldErrors()).containsOnlyKeys("reason"));
        verifyNoInteractions(employees, history);
    }
}
