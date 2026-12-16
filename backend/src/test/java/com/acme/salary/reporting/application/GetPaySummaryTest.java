package com.acme.salary.reporting.application;

import java.util.List;

import com.acme.salary.employee.application.EmployeeValidationException;
import com.acme.salary.employee.persistence.DepartmentRepository;
import com.acme.salary.reporting.persistence.SalaryReportRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class GetPaySummaryTest {

    private final SalaryReportRepository reports = mock(SalaryReportRepository.class);
    private final DepartmentRepository departments = mock(DepartmentRepository.class);
    private final GetPaySummary service = new GetPaySummary(reports, departments);

    @Test
    void absentFiltersReadAllCurrenciesWithoutDepartmentLookup() {
        var criteria = new PaySummaryCriteria(null, null, null);
        when(reports.summarize(criteria)).thenReturn(List.of());

        assertThat(service.get(null, null, null)).isEmpty();
        verify(reports).summarize(criteria);
        verifyNoInteractions(departments);
    }

    @Test
    void combinesFiltersAndAllowsCurrencyIndependentlyOfCountry() {
        when(departments.existsByCode("ENG")).thenReturn(true);
        var criteria = new PaySummaryCriteria("IN", "ENG", "USD");
        when(reports.summarize(criteria)).thenReturn(List.of());

        assertThat(service.get("IN", "ENG", "USD")).isEmpty();
        verify(reports).summarize(criteria);
        verify(departments).existsByCode("ENG");
    }

    @ParameterizedTest
    @CsvSource(value = {
            "ZZ|<absent>|<absent>|country", "in|<absent>|<absent>|country",
            " IN |<absent>|<absent>|country", "''|<absent>|<absent>|country",
            "<absent>|<absent>|EUR|currency", "<absent>|<absent>|usd|currency",
            "<absent>|<absent>| USD |currency", "<absent>|<absent>|''|currency",
            "<absent>|UNKNOWN|<absent>|department", "<absent>|eng|<absent>|department",
            "<absent>| ENG |<absent>|department", "<absent>|''|<absent>|department"
    }, delimiter = '|', nullValues = "<absent>", ignoreLeadingAndTrailingWhitespace = false)
    void rejectsNoncanonicalOrUnknownFiltersExactlyLikeTheDirectory(
            String country, String department, String currency, String field) {
        assertThatThrownBy(() -> service.get(country, department, currency))
                .isInstanceOfSatisfying(EmployeeValidationException.class,
                        ex -> assertThat(ex.fieldErrors()).containsOnlyKeys(field));
        verifyNoInteractions(reports);
    }

    @Test
    void reportsAllInvalidFieldsBeforeReadingSalaries() {
        assertThatThrownBy(() -> service.get("ZZ", "UNKNOWN", "EUR"))
                .isInstanceOfSatisfying(EmployeeValidationException.class,
                        ex -> assertThat(ex.fieldErrors()).containsOnlyKeys("country", "department", "currency"));
        verifyNoInteractions(reports);
    }
}
