package com.acme.salary.employee.persistence;

import java.util.List;

import org.springframework.data.repository.Repository;

public interface DepartmentRepository extends Repository<DepartmentEntity, String> {

    boolean existsByCode(String code);

    List<DepartmentEntity> findAllByOrderByCodeAsc();
}
