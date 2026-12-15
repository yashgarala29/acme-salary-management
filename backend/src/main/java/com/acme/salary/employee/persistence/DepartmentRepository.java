package com.acme.salary.employee.persistence;

import org.springframework.data.repository.Repository;

public interface DepartmentRepository extends Repository<DepartmentEntity, String> {

    boolean existsByCode(String code);
}
