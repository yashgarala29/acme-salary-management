package com.acme.salary.employee.persistence;

import java.sql.Types;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.acme.salary.employee.application.PageRequest;
import com.acme.salary.employee.domain.AnnualSalary;
import com.acme.salary.employee.domain.Employee;
import com.acme.salary.employee.domain.SalaryChange;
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

    public long countByEmployeeId(UUID employeeId) {
        return jdbc.sql("SELECT COUNT(*) FROM salary_change WHERE employee_id = :employeeId")
                .param("employeeId", employeeId.toString())
                .query(Long.class)
                .single();
    }

    public List<SalaryChange> findPage(UUID employeeId, PageRequest page) {
        return jdbc.sql("""
                        SELECT version, previous_salary_minor, new_salary_minor, currency, reason, changed_by, changed_at
                        FROM salary_change
                        WHERE employee_id = :employeeId
                        ORDER BY version DESC
                        LIMIT :size OFFSET :offset
                        """)
                .param("employeeId", employeeId.toString())
                .param("size", page.size())
                .param("offset", page.offset())
                .query((row, index) -> {
                    String currency = row.getString("currency");
                    long previous = row.getLong("previous_salary_minor");
                    AnnualSalary previousSalary = row.wasNull() ? null : AnnualSalary.fromMinorUnits(previous, currency);
                    return new SalaryChange(
                            row.getInt("version"),
                            previousSalary,
                            AnnualSalary.fromMinorUnits(row.getLong("new_salary_minor"), currency),
                            row.getString("reason"),
                            row.getString("changed_by"),
                            Instant.parse(row.getString("changed_at")));
                })
                .list();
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
