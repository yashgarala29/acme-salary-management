package com.acme.salary.catalog.application;

import java.util.List;

import com.acme.salary.catalog.application.GetCatalogs.Entry;
import com.acme.salary.catalog.web.CatalogOption;
import com.acme.salary.catalog.web.CatalogResponse;
import com.acme.salary.employee.domain.AnnualSalary;
import com.acme.salary.employee.domain.Employee;
import com.acme.salary.employee.domain.SupportedCountry;
import com.acme.salary.employee.domain.SupportedCurrency;
import com.acme.salary.employee.persistence.DepartmentEntity;
import com.acme.salary.employee.persistence.DepartmentRepository;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GetCatalogsTest {

    private final DepartmentRepository departments = mock(DepartmentRepository.class);
    private final GetCatalogs useCase = new GetCatalogs(departments);

    @Test
    void returnsAllSupportedCountriesCurrenciesAndSortedDepartmentsWithExactLabels() {
        when(departments.findAllByOrderByCodeAsc()).thenReturn(List.of(
                new DepartmentEntity("SALES", "Sales"),
                new DepartmentEntity("ENG", "Engineering"),
                new DepartmentEntity("OPS", "Operations")));

        var catalogs = useCase.get();

        assertThat(catalogs.countries()).containsExactly(
                new Entry("GB", "United Kingdom"),
                new Entry("IN", "India"),
                new Entry("US", "United States"));
        assertThat(catalogs.currencies()).containsExactly(
                new Entry("GBP", "British Pound"),
                new Entry("INR", "Indian Rupee"),
                new Entry("USD", "US Dollar"));
        assertThat(catalogs.departments()).containsExactly(
                new Entry("ENG", "Engineering"),
                new Entry("OPS", "Operations"),
                new Entry("SALES", "Sales"));

        assertThat(catalogs.countries()).extracting(Entry::code).doesNotHaveDuplicates();
        assertThat(catalogs.currencies()).extracting(Entry::code).doesNotHaveDuplicates();
        assertThat(catalogs.departments()).extracting(Entry::code).doesNotHaveDuplicates();
        verify(departments).findAllByOrderByCodeAsc();
    }

    @Test
    void includesAdditionalDatabaseDepartmentInAlphabeticalCodeOrder() {
        when(departments.findAllByOrderByCodeAsc()).thenReturn(List.of(
                new DepartmentEntity("ENG", "Engineering"),
                new DepartmentEntity("FIN", "Finance"),
                new DepartmentEntity("OPS", "Operations"),
                new DepartmentEntity("SALES", "Sales")));

        var catalogs = useCase.get();

        assertThat(catalogs.departments()).containsExactly(
                new Entry("ENG", "Engineering"),
                new Entry("FIN", "Finance"),
                new Entry("OPS", "Operations"),
                new Entry("SALES", "Sales"));
    }

    @Test
    void returnsNonNullEmptyDepartmentsWhenDatabaseHasNoRowsOrReturnsNull() {
        when(departments.findAllByOrderByCodeAsc()).thenReturn(List.of());
        var emptyResult = useCase.get();
        assertThat(emptyResult.departments()).isNotNull().isEmpty();
        assertThat(emptyResult.countries()).hasSize(3);
        assertThat(emptyResult.currencies()).hasSize(3);

        when(departments.findAllByOrderByCodeAsc()).thenReturn(null);
        var nullSafeResult = useCase.get();
        assertThat(nullSafeResult.departments()).isNotNull().isEmpty();

        var nullSafeResponse = new CatalogResponse(null, null, null);
        assertThat(nullSafeResponse.countries()).isNotNull().isEmpty();
        assertThat(nullSafeResponse.currencies()).isNotNull().isEmpty();
        assertThat(nullSafeResponse.departments()).isNotNull().isEmpty();

        var populatedResponse = new CatalogResponse(
                List.of(new CatalogOption("GB", "United Kingdom")),
                List.of(new CatalogOption("GBP", "British Pound")),
                List.of(new CatalogOption("ENG", "Engineering")));
        assertThat(populatedResponse.countries()).containsExactly(new CatalogOption("GB", "United Kingdom"));
    }

    @Test
    void preservesExactValidationConsistencyBetweenCatalogEnumsAndDomainPredicates() {
        for (SupportedCountry country : SupportedCountry.values()) {
            assertThat(Employee.supportsCountry(country.code())).isTrue();
            assertThat(Employee.supportsCountry(country.code().toLowerCase())).isFalse();
            assertThat(Employee.supportsCountry(" " + country.code() + " ")).isFalse();
        }
        assertThat(Employee.supportsCountry("FR")).isFalse();
        assertThat(Employee.supportsCountry(null)).isFalse();

        for (SupportedCurrency currency : SupportedCurrency.values()) {
            assertThat(AnnualSalary.supportsCurrency(currency.code())).isTrue();
            assertThat(AnnualSalary.supportsCurrency(currency.code().toLowerCase())).isFalse();
            assertThat(AnnualSalary.supportsCurrency(" " + currency.code() + " ")).isFalse();
        }
        assertThat(AnnualSalary.supportsCurrency("EUR")).isFalse();
        assertThat(AnnualSalary.supportsCurrency(null)).isFalse();
    }

    @Test
    void propagatesDepartmentRepositoryFailures() {
        var failure = new DataAccessResourceFailureException("database unavailable");
        when(departments.findAllByOrderByCodeAsc()).thenThrow(failure);

        assertThatThrownBy(useCase::get).isSameAs(failure);
    }
}
