package com.acme.salary.employee.application;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

import com.acme.salary.employee.domain.SalaryChange;
import com.acme.salary.employee.persistence.EmployeeRepository;
import com.acme.salary.employee.persistence.SalaryChangeEntity;
import com.acme.salary.employee.persistence.SalaryHistoryRepository;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GetSalaryHistory {

    private final EmployeeRepository employees;
    private final SalaryHistoryRepository history;

    public GetSalaryHistory(EmployeeRepository employees, SalaryHistoryRepository history) {
        this.employees = employees;
        this.history = history;
    }

    @Transactional(readOnly = true)
    public PageResult<SalaryChange> get(UUID employeeId, String page, String size) {
        var errors = new LinkedHashMap<String, String>();
        PageRequest pagination = PageRequest.parse(page, size, errors);
        if (!errors.isEmpty()) {
            throw new EmployeeValidationException(errors);
        }
        if (!employees.existsById(employeeId)) {
            throw new EmployeeNotFoundException();
        }
        String rawEmployeeId = employeeId.toString();
        if (pagination.offset() > Integer.MAX_VALUE) {
            long total = history.countByEmployeeId(rawEmployeeId);
            return new PageResult<>(List.of(), pagination, total);
        }
        Page<SalaryChangeEntity> result = history.findByEmployeeIdOrderByVersionDesc(
                rawEmployeeId,
                org.springframework.data.domain.PageRequest.of(pagination.page(), pagination.size()));
        List<SalaryChange> items = result.getContent().stream()
                .map(SalaryChangeEntity::toDomain)
                .toList();
        return new PageResult<>(items, pagination, result.getTotalElements());
    }
}
