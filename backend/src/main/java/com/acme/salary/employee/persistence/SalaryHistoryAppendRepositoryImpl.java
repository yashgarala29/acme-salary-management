package com.acme.salary.employee.persistence;

import com.acme.salary.employee.domain.AnnualSalary;
import com.acme.salary.employee.domain.Employee;
import jakarta.persistence.EntityManager;

class SalaryHistoryAppendRepositoryImpl implements SalaryHistoryAppendRepository {

    private final EntityManager entityManager;

    SalaryHistoryAppendRepositoryImpl(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    public void insertOpeningSalary(Employee employee, String actor, String reason) {
        entityManager.persist(SalaryChangeEntity.opening(employee, actor, reason));
        entityManager.flush();
    }

    @Override
    public void insertRevision(Employee revised, AnnualSalary previousSalary, String actor, String reason) {
        entityManager.persist(SalaryChangeEntity.revision(revised, previousSalary, actor, reason));
        entityManager.flush();
    }
}
