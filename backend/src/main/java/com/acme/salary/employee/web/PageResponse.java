package com.acme.salary.employee.web;

import java.util.List;
import java.util.function.Function;

import com.acme.salary.employee.application.PageResult;

record PageResponse<T>(
        List<T> items,
        int page,
        int size,
        long totalElements,
        long totalPages,
        boolean hasNext,
        boolean hasPrevious) {

    static <S, T> PageResponse<T> from(PageResult<S> page, Function<S, T> itemMapper) {
        return new PageResponse<>(page.items().stream().map(itemMapper).toList(),
                page.page(), page.size(), page.totalElements(), page.totalPages(), page.hasNext(), page.hasPrevious());
    }
}
