package com.acme.salary.employee.web;

import java.util.List;

import com.acme.salary.employee.application.EmployeeSearchPage;

record EmployeePageResponse(
        List<EmployeeResponse> items,
        int page,
        int size,
        long totalElements,
        long totalPages,
        boolean hasNext,
        boolean hasPrevious) {

    static EmployeePageResponse from(EmployeeSearchPage page) {
        return new EmployeePageResponse(page.items().stream().map(EmployeeResponse::from).toList(),
                page.page(), page.size(), page.totalElements(), page.totalPages(), page.hasNext(), page.hasPrevious());
    }
}
