package com.acme.salary.employee.application;

import java.util.List;
import java.util.Map;

import com.acme.salary.employee.application.EmployeeSearchCriteria.Direction;
import com.acme.salary.employee.application.EmployeeSearchCriteria.Sort;
import com.acme.salary.employee.domain.Employee;
import com.acme.salary.employee.persistence.DepartmentRepository;
import com.acme.salary.employee.persistence.EmployeeSearchRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SearchEmployeesTest {

    private final EmployeeSearchRepository employees = mock(EmployeeSearchRepository.class);
    private final DepartmentRepository departments = mock(DepartmentRepository.class);
    private final SearchEmployees useCase = new SearchEmployees(employees, departments);

    @Test
    void defaultsToFirstPageOfTwentyFiveSortedByEmployeeCode() {
        var empty = new PageResult<Employee>(List.of(), new PageRequest(0, 25), 0);
        when(employees.search(any())).thenReturn(empty);

        assertThat(useCase.search(request(Map.of()))).isEqualTo(empty);
        verify(employees).search(new EmployeeSearchCriteria(null, null, null, null, null, null,
                new PageRequest(0, 25), Sort.EMPLOYEE_CODE, Direction.ASC));
        assertThat(empty.totalPages()).isZero();
        assertThat(empty.hasNext()).isFalse();
        assertThat(empty.hasPrevious()).isFalse();
    }

    @Test
    void stripsSurroundingWhitespaceAndPreservesSearchCharacters() {
        String search = "山田_%! ";
        useCase.search(request(Map.of("q", " 	" + search)));

        verify(employees).search(new EmployeeSearchCriteria(search.strip(), null, null, null, null, null,
                new PageRequest(0, 25), Sort.EMPLOYEE_CODE, Direction.ASC));
    }

    @Test
    void treatsBlankSearchAsAbsent() {
        useCase.search(request(Map.of("q", " 	 ")));

        verify(employees).search(new EmployeeSearchCriteria(null, null, null, null, null, null,
                new PageRequest(0, 25), Sort.EMPLOYEE_CODE, Direction.ASC));
    }

    @Test
    void measuresSearchLengthInUnicodeCodePoints() {
        String search = "𠮷".repeat(100);
        useCase.search(request(Map.of("q", search)));
        verify(employees).search(new EmployeeSearchCriteria(search, null, null, null, null, null,
                new PageRequest(0, 25), Sort.EMPLOYEE_CODE, Direction.ASC));
        assertThatThrownBy(() -> useCase.search(request(Map.of("q", search + "a"))))
                .isInstanceOfSatisfying(EmployeeValidationException.class,
                        ex -> assertThat(ex.fieldErrors()).containsOnlyKeys("q"));
    }

    @Test
    void convertsEqualSalaryBoundsExactlyAndAllowsMaximumPageAndSize() {
        when(departments.existsByCode("ENG")).thenReturn(true);
        useCase.search(request(Map.of(
                "country", "IN", "department", "ENG", "currency", "INR",
                "minSalary", "99999999999999.99", "maxSalary", "99999999999999.99",
                "page", "2147483647", "size", "100", "sort", "annualAmount", "direction", "DESC")));

        var criteria = new EmployeeSearchCriteria(null, "IN", "ENG", "INR",
                9_999_999_999_999_999L, 9_999_999_999_999_999L, new PageRequest(Integer.MAX_VALUE, 100),
                Sort.ANNUAL_AMOUNT, Direction.DESC);
        verify(employees).search(criteria);
        assertThat(criteria.pagination().offset()).isEqualTo(214_748_364_700L);
    }

    @ParameterizedTest
    @CsvSource({
            "country, ZZ, country",
            "department, MISSING, department",
            "currency, EUR, currency",
            "minSalary, 100.01, currency",
            "maxSalary, 100.01, currency",
            "page, -1, page",
            "page, 2147483648, page",
            "page, 1.5, page",
            "size, 0, size",
            "size, -1, size",
            "size, 101, size",
            "size, large, size",
            "sort, id, sort",
            "sort, annualAmount, sort",
            "direction, sideways, direction"
    })
    void rejectsInvalidFilterPaginationOrSortBeforeQueryingEmployees(String parameter, String value, String field) {
        assertThatThrownBy(() -> useCase.search(request(Map.of(parameter, value))))
                .isInstanceOfSatisfying(EmployeeValidationException.class,
                        ex -> assertThat(ex.fieldErrors()).containsOnlyKeys(field));
        verifyNoInteractions(employees);
    }

    @Test
    void rejectsReversedBoundsAndInvalidPrecision() {
        assertThatThrownBy(() -> useCase.search(request(Map.of("currency", "GBP", "minSalary", "1.01",
                "maxSalary", "1.00"))))
                .isInstanceOfSatisfying(EmployeeValidationException.class,
                        ex -> assertThat(ex.fieldErrors()).containsOnlyKeys("maxSalary"));
        assertThatThrownBy(() -> useCase.search(request(Map.of("currency", "GBP", "minSalary", "1.001"))))
                .isInstanceOfSatisfying(EmployeeValidationException.class,
                        ex -> assertThat(ex.fieldErrors()).containsOnlyKeys("minSalary"));
        verifyNoInteractions(employees);
    }

    @Test
    void calculatesPageMetadataWithoutIntegerOverflow() {
        var first = new PageResult<>(List.of(), new PageRequest(0, 25), 51);
        assertThat(first.totalPages()).isEqualTo(3);
        assertThat(first.hasNext()).isTrue();
        assertThat(first.hasPrevious()).isFalse();
        var last = new PageResult<>(List.of(), new PageRequest(2, 25), 51);
        assertThat(last.hasNext()).isFalse();
        assertThat(last.hasPrevious()).isTrue();
        var largest = new PageResult<>(List.of(), new PageRequest(Integer.MAX_VALUE, 1), Long.MAX_VALUE);
        assertThat(largest.totalPages()).isEqualTo(Long.MAX_VALUE);
        assertThat(largest.hasNext()).isTrue();
        assertThat(new PageResult<>(List.of(), new PageRequest(0, 100), Long.MAX_VALUE).totalPages())
                .isEqualTo(92_233_720_368_547_759L);
    }

    private static SearchEmployees.Request request(Map<String, String> parameters) {
        return new SearchEmployees.Request(parameters.get("q"), parameters.get("country"),
                parameters.get("department"), parameters.get("currency"), parameters.get("minSalary"),
                parameters.get("maxSalary"), parameters.get("page"), parameters.get("size"),
                parameters.get("sort"), parameters.get("direction"));
    }
}
