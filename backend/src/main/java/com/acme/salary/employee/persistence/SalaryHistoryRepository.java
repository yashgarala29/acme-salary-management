package com.acme.salary.employee.persistence;

import java.sql.Types;
import java.time.Instant;

import com.acme.salary.employee.domain.AnnualSalary;
import com.acme.salary.employee.domain.Employee;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class SalaryHistoryRepository {

    private final JdbcClient jdbc;

    public SalaryHistoryRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void insertOpeningSalary(Employee employee, String actor, String reason) {
        insert(employee, null, actor, reason, employee.createdAt());
    }

    public void insertRevision(Employee revised, AnnualSalary previousSalary, String actor, String reason) {
        insert(revised, previousSalary.minorUnits(), actor, reason, revised.updatedAt());
    }

    private void insert(Employee employee, Long previousMinorUnits, String actor, String reason, Instant changedAt) {
        int inserted = jdbc.sql("""
                        INSERT INTO salary_change (
                            employee_id, version, previous_salary_minor, new_salary_minor,
                            currency, reason, changed_by, changed_at
                        ) VALUES (
                            :employeeId, :version, :previousSalary, :salary,
                            :currency, :reason, :actor, :changedAt
                        )
                        """)
                .param("employeeId", employee.id().toString())
                .param("version", employee.version())
                .param("previousSalary", previousMinorUnits, Types.BIGINT)
                .param("salary", employee.salary().minorUnits())
                .param("currency", employee.salary().currency())
                .param("reason", reason)
                .param("actor", actor)
                .param("changedAt", changedAt.toString())
                .update();
        if (inserted != 1) {
            throw new IllegalStateException("Salary history insert did not write one row");
        }
    }
}
