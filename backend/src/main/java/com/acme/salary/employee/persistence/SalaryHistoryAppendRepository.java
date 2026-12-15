package com.acme.salary.employee.persistence;

import com.acme.salary.employee.domain.AnnualSalary;
import com.acme.salary.employee.domain.Employee;

public interface SalaryHistoryAppendRepository {

    void insertOpeningSalary(Employee employee, String actor, String reason);

    void insertRevision(Employee revised, AnnualSalary previousSalary, String actor, String reason);
}
