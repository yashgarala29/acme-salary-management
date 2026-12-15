package com.acme.salary.employee.persistence;

import java.util.Optional;
import java.util.UUID;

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
        return jdbc.sql("SELECT " + EmployeeRowMapper.COLUMNS + "FROM employee WHERE id = :id")
                .param("id", id.toString())
                .query(EmployeeRowMapper.INSTANCE)
                .optional();
    }

    public boolean existsById(UUID id) {
        return jdbc.sql("SELECT 1 FROM employee WHERE id = :id")
                .param("id", id.toString())
                .query(Integer.class)
                .optional()
                .isPresent();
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
