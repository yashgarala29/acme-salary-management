package com.acme.salary.employee.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.Repository;

public interface SalaryHistoryRepository
        extends Repository<SalaryChangeEntity, SalaryChangeId>, SalaryHistoryAppendRepository {

    Page<SalaryChangeEntity> findByEmployeeIdOrderByVersionDesc(String employeeId, Pageable pageable);

    long countByEmployeeId(String employeeId);
}
