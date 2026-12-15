package com.acme.salary.employee.persistence;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import com.acme.salary.employee.domain.AnnualSalary;
import com.acme.salary.employee.domain.Employee;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class EmployeeRepository {

    private final JdbcClient jdbc;

    public EmployeeRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public boolean insert(Employee employee) {
        return jdbc.sql("""
                        INSERT INTO employee (
                            id, employee_code, display_name, country_code, department_code,
                            currency, annual_salary_minor, version, created_at, updated_at
                        ) VALUES (
                            :id, :code, :name, :country, :department,
                            :currency, :salary, :version, :createdAt, :updatedAt
                        )
                        ON CONFLICT (employee_code) DO NOTHING
                        """)
                .param("id", employee.id().toString())
                .param("code", employee.employeeCode())
                .param("name", employee.displayName())
                .param("country", employee.country())
                .param("department", employee.department())
                .param("currency", employee.salary().currency())
                .param("salary", employee.salary().minorUnits())
                .param("version", employee.version())
                .param("createdAt", employee.createdAt().toString())
                .param("updatedAt", employee.updatedAt().toString())
                .update() == 1;
    }

    public Optional<Employee> findById(UUID id) {
        return jdbc.sql("""
                        SELECT id, employee_code, display_name, country_code, department_code,
                               currency, annual_salary_minor, version, created_at, updated_at
                        FROM employee WHERE id = :id
                        """)
                .param("id", id.toString())
                .query((row, index) -> new Employee(
                        UUID.fromString(row.getString("id")),
                        row.getString("employee_code"),
                        row.getString("display_name"),
                        row.getString("country_code"),
                        row.getString("department_code"),
                        AnnualSalary.fromMinorUnits(row.getLong("annual_salary_minor"), row.getString("currency")),
                        row.getInt("version"),
                        Instant.parse(row.getString("created_at")),
                        Instant.parse(row.getString("updated_at"))))
                .optional();
    }
}
