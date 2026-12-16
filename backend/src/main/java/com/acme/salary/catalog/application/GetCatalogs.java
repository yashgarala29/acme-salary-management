package com.acme.salary.catalog.application;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

import com.acme.salary.employee.domain.SupportedCountry;
import com.acme.salary.employee.domain.SupportedCurrency;
import com.acme.salary.employee.persistence.DepartmentEntity;
import com.acme.salary.employee.persistence.DepartmentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GetCatalogs {

    private final DepartmentRepository departments;

    public GetCatalogs(DepartmentRepository departments) {
        this.departments = departments;
    }

    @Transactional(readOnly = true)
    public Catalogs get() {
        List<Entry> countries = Arrays.stream(SupportedCountry.values())
                .map(country -> new Entry(country.code(), country.label()))
                .sorted(Comparator.comparing(Entry::code))
                .toList();
        List<Entry> currencies = Arrays.stream(SupportedCurrency.values())
                .map(currency -> new Entry(currency.code(), currency.label()))
                .sorted(Comparator.comparing(Entry::code))
                .toList();
        List<DepartmentEntity> storedDepartments = departments.findAllByOrderByCodeAsc();
        List<Entry> departmentEntries = (storedDepartments == null ? List.<DepartmentEntity>of() : storedDepartments)
                .stream()
                .map(department -> new Entry(department.getCode(), department.getName()))
                .sorted(Comparator.comparing(Entry::code))
                .toList();
        return new Catalogs(countries, currencies, departmentEntries);
    }

    public record Catalogs(List<Entry> countries, List<Entry> currencies, List<Entry> departments) {

        public Catalogs {
            countries = countries == null ? List.of() : List.copyOf(countries);
            currencies = currencies == null ? List.of() : List.copyOf(currencies);
            departments = departments == null ? List.of() : List.copyOf(departments);
        }
    }

    public record Entry(String code, String label) {}
}
