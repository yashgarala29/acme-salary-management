package com.acme.salary.employee.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.acme.salary.employee.domain.AnnualSalary;
import com.acme.salary.employee.domain.Employee;
import com.acme.salary.employee.domain.SalaryChange;
import com.acme.salary.employee.persistence.EmployeeRepository;
import com.acme.salary.employee.persistence.SalaryChangeEntity;
import com.acme.salary.employee.persistence.SalaryHistoryRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.data.domain.PageImpl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class GetSalaryHistoryTest {

    private static final UUID EMPLOYEE_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private final EmployeeRepository employees = mock(EmployeeRepository.class);
    private final SalaryHistoryRepository history = mock(SalaryHistoryRepository.class);
    private final GetSalaryHistory useCase = new GetSalaryHistory(employees, history);

    @Test
    void countsAndFetchesTheEmployeeHistoryWithDirectoryDefaults() {
        var salary = AnnualSalary.parse("600000", "INR");
        var recordedAt = Instant.parse("2026-01-01T00:00:00Z");
        var employee = new Employee(EMPLOYEE_ID, "EMP-1", "Employee", "IN", "ENG", salary, 1, recordedAt, recordedAt);
        var entity = SalaryChangeEntity.opening(employee, "hr1", "Starting salary");
        var expected = new SalaryChange(1, null, salary, "Starting salary", "hr1", recordedAt);
        var page = new PageRequest(0, 25);
        var springPageable = org.springframework.data.domain.PageRequest.of(0, 25);

        when(employees.existsById(EMPLOYEE_ID)).thenReturn(true);
        when(history.findByEmployeeIdOrderByVersionDesc(EMPLOYEE_ID.toString(), springPageable))
                .thenReturn(new PageImpl<>(List.of(entity), springPageable, 1L));

        assertThat(useCase.get(EMPLOYEE_ID, null, null)).isEqualTo(new PageResult<>(List.of(expected), page, 1));
        verify(history).findByEmployeeIdOrderByVersionDesc(EMPLOYEE_ID.toString(), springPageable);
        verify(history, never()).countByEmployeeId(any());
    }

    @Test
    void distinguishesAMissingEmployeeFromAnEmptyPage() {
        assertThatThrownBy(() -> useCase.get(EMPLOYEE_ID, null, null)).isInstanceOf(EmployeeNotFoundException.class);
        verifyNoInteractions(history);
    }

    @ParameterizedTest
    @CsvSource(value = {
            "-1|<absent>|page", "2147483648|<absent>|page", "1.5|<absent>|page",
            "<absent>|0|size", "<absent>|-1|size", "<absent>|101|size", "<absent>|abc|size", "<absent>|''|size"
    }, delimiter = '|', nullValues = "<absent>")
    void reportsTheInvalidPaginationFieldBeforeQuerying(String page, String size, String field) {
        assertThatThrownBy(() -> useCase.get(EMPLOYEE_ID, page, size))
                .isInstanceOfSatisfying(EmployeeValidationException.class,
                        ex -> assertThat(ex.fieldErrors()).containsOnlyKeys(field));
        verifyNoInteractions(employees, history);
    }

    @Test
    void retainsTotalsAndSkipsSelectWhenTheOffsetExceedsIntegerMaxValue() {
        when(employees.existsById(EMPLOYEE_ID)).thenReturn(true);
        when(history.countByEmployeeId(EMPLOYEE_ID.toString())).thenReturn(30L);

        var empty = useCase.get(EMPLOYEE_ID, "2147483647", "100");

        assertThat(empty.items()).isEmpty();
        assertThat(empty.request().offset()).isEqualTo(214_748_364_700L);
        assertThat(empty.totalElements()).isEqualTo(30);
        assertThat(empty.totalPages()).isEqualTo(1);
        assertThat(empty.hasNext()).isFalse();
        assertThat(empty.hasPrevious()).isTrue();
        verify(history).countByEmployeeId(EMPLOYEE_ID.toString());
        verify(history, never()).findByEmployeeIdOrderByVersionDesc(eq(EMPLOYEE_ID.toString()), any());
    }

    @Test
    void preservesEmptyBeyondEndPageMetadataWithoutDuplicateCount() {
        var page = new PageRequest(2, 25);
        var springPageable = org.springframework.data.domain.PageRequest.of(2, 25);
        when(employees.existsById(EMPLOYEE_ID)).thenReturn(true);
        when(history.findByEmployeeIdOrderByVersionDesc(EMPLOYEE_ID.toString(), springPageable))
                .thenReturn(new PageImpl<>(List.of(), springPageable, 30L));

        var empty = useCase.get(EMPLOYEE_ID, "2", "25");

        assertThat(empty.items()).isEmpty();
        assertThat(empty.request()).isEqualTo(page);
        assertThat(empty.totalElements()).isEqualTo(30);
        assertThat(empty.totalPages()).isEqualTo(2);
        assertThat(empty.hasNext()).isFalse();
        assertThat(empty.hasPrevious()).isTrue();
        verify(history, never()).countByEmployeeId(any());
    }
}
