package com.acme.salary.employee;

import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;

import com.acme.salary.employee.application.GetEmployee;
import com.acme.salary.employee.application.EmployeeNotFoundException;
import com.acme.salary.employee.persistence.EmployeeRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@DirtiesContext
class EmployeeJpaIntegrationTest {

    @TempDir
    static Path directory;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("ACME_DB_PATH", () -> directory.resolve("employee-jpa.db").toString());
    }

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private EmployeeRepository employees;
    @Autowired
    private GetEmployee getEmployee;

    @Test
    void readsExistingTextUuidNanosecondTimestampMaximumSalaryAndVersionExactly() {
        UUID id = UUID.randomUUID();
        String timestamp = "2026-01-02T03:04:05.123456789Z";
        jdbc.update("""
                INSERT INTO employee VALUES (?, 'JPA-COMPAT', 'Existing employee', 'GB', 'ENG', 'GBP',
                                             9999999999999999, 7, ?, ?)
                """, id.toString(), timestamp, timestamp);

        var result = getEmployee.get(id);
        assertThat(result.id()).isEqualTo(id);
        assertThat(result.salary().minorUnits()).isEqualTo(9_999_999_999_999_999L);
        assertThat(result.salary().amount()).isEqualTo("99999999999999.99");
        assertThat(result.version()).isEqualTo(7);
        assertThat(result.createdAt()).isEqualTo(Instant.parse(timestamp));
        assertThat(result.updatedAt()).isEqualTo(result.createdAt());
        assertThat(employees.existsById(id)).isTrue();
        assertThat(jdbc.queryForObject("SELECT typeof(id) FROM employee WHERE id = ?", String.class,
                id.toString())).isEqualTo("text");
        assertThat(jdbc.queryForObject("SELECT typeof(annual_salary_minor) FROM employee WHERE id = ?",
                String.class, id.toString())).isEqualTo("integer");
    }

    @Test
    void missingEmployeeRemainsAbsentAcrossDetailAndExistenceQueries() {
        UUID id = UUID.randomUUID();
        assertThat(employees.existsById(id)).isFalse();
        assertThat(employees.findById(id)).isEmpty();
        assertThatThrownBy(() -> getEmployee.get(id)).isInstanceOf(EmployeeNotFoundException.class);
    }
}
