package com.acme.salary.employee.persistence;


import com.acme.salary.employee.domain.Employee;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class EmployeeJdbcWrites {

    private final JdbcClient jdbc;

    public EmployeeJdbcWrites(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public boolean updateSalaryIfVersionMatches(Employee revised, int expectedVersion) {
        return jdbc.sql("""
                        UPDATE employee
                        SET annual_salary_minor = :salary,
                            version = version + 1,
                            updated_at = :updatedAt
                        WHERE id = :id AND version = :expectedVersion
                        """)
                .param("salary", revised.salary().minorUnits())
                .param("updatedAt", revised.updatedAt().toString())
                .param("id", revised.id().toString())
                .param("expectedVersion", expectedVersion)
                .update() == 1;
    }
}
