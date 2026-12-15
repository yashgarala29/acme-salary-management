package com.acme.salary.employee.application;

import java.util.UUID;

import com.acme.salary.employee.domain.Employee;
import com.acme.salary.employee.persistence.EmployeeEntity;
import com.acme.salary.employee.persistence.EmployeeRepository;
import org.springframework.stereotype.Service;

@Service
public class GetEmployee {

    private final EmployeeRepository employees;

    public GetEmployee(EmployeeRepository employees) {
        this.employees = employees;
    }

    public Employee get(UUID id) {
        return employees.findById(id).map(EmployeeEntity::toDomain).orElseThrow(EmployeeNotFoundException::new);
    }
}
