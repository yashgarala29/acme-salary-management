package com.acme.salary.employee.persistence;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.acme.salary.employee.application.PageRequest;
import com.acme.salary.employee.domain.AnnualSalary;
import com.acme.salary.employee.domain.Employee;
import com.acme.salary.employee.domain.SalaryChange;
import jakarta.persistence.EntityManager;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class SalaryHistoryRepository implements SalaryHistoryAppendRepository {

    private final JdbcClient jdbc;
    private final SalaryHistoryAppendRepositoryImpl writer;

    public SalaryHistoryRepository(JdbcClient jdbc, EntityManager entityManager) {
        this.jdbc = jdbc;
        this.writer = new SalaryHistoryAppendRepositoryImpl(entityManager);
    }

    @Override
    public void insertOpeningSalary(Employee employee, String actor, String reason) {
        writer.insertOpeningSalary(employee, actor, reason);
    }

    @Override
    public void insertRevision(Employee revised, AnnualSalary previousSalary, String actor, String reason) {
        writer.insertRevision(revised, previousSalary, actor, reason);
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
}
