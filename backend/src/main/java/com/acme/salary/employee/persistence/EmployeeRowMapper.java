package com.acme.salary.employee.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.UUID;

import com.acme.salary.employee.domain.AnnualSalary;
import com.acme.salary.employee.domain.Employee;
import org.springframework.jdbc.core.RowMapper;

final class EmployeeRowMapper implements RowMapper<Employee> {

    static final String COLUMNS = """
            id, employee_code, display_name, country_code, department_code,
            currency, annual_salary_minor, version, created_at, updated_at
            """;
    static final EmployeeRowMapper INSTANCE = new EmployeeRowMapper();

    private EmployeeRowMapper() {}

    @Override
    public Employee mapRow(ResultSet row, int index) throws SQLException {
        return new Employee(
                UUID.fromString(row.getString("id")),
                row.getString("employee_code"),
                row.getString("display_name"),
                row.getString("country_code"),
                row.getString("department_code"),
                AnnualSalary.fromMinorUnits(row.getLong("annual_salary_minor"), row.getString("currency")),
                row.getInt("version"),
                Instant.parse(row.getString("created_at")),
                Instant.parse(row.getString("updated_at")));
    }
}
