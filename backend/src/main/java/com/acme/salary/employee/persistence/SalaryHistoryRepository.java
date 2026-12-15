package com.acme.salary.employee.persistence;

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
        int inserted = jdbc.sql("""
                        INSERT INTO salary_change (
                            employee_id, version, previous_salary_minor, new_salary_minor,
                            currency, reason, changed_by, changed_at
                        ) VALUES (
                            :employeeId, :version, NULL, :salary,
                            :currency, :reason, :actor, :changedAt
                        )
                        """)
                .param("employeeId", employee.id().toString())
                .param("version", employee.version())
                .param("salary", employee.salary().minorUnits())
                .param("currency", employee.salary().currency())
                .param("reason", reason)
                .param("actor", actor)
                .param("changedAt", employee.createdAt().toString())
                .update();
        if (inserted != 1) {
            throw new IllegalStateException("Opening salary insert did not write one row");
        }
    }
}
