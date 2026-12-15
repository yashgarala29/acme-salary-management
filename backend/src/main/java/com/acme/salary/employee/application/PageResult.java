package com.acme.salary.employee.application;

import java.util.List;

public record PageResult<T>(List<T> items, PageRequest request, long totalElements) {

    public PageResult {
        items = List.copyOf(items);
    }

    public int page() {
        return request.page();
    }

    public int size() {
        return request.size();
    }

    public long totalPages() {
        int pageSize = size();
        return totalElements / pageSize + (totalElements % pageSize == 0 ? 0 : 1);
    }

    public boolean hasNext() {
        return (long) page() + 1 < totalPages();
    }

    public boolean hasPrevious() {
        return page() > 0;
    }
}
