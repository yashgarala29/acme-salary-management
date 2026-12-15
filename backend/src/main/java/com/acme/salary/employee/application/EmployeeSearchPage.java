package com.acme.salary.employee.application;

import java.util.List;

import com.acme.salary.employee.domain.Employee;

public record EmployeeSearchPage(List<Employee> items, int page, int size, long totalElements) {

    public EmployeeSearchPage {
        items = List.copyOf(items);
    }

    public long totalPages() {
        return totalElements / size + (totalElements % size == 0 ? 0 : 1);
    }

    public boolean hasNext() {
        return (long) page + 1 < totalPages();
    }

    public boolean hasPrevious() {
        return page > 0;
    }
}
