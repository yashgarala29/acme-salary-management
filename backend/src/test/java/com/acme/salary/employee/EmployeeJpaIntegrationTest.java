package com.acme.salary.employee;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.acme.salary.employee.application.EmployeeNotFoundException;
import com.acme.salary.employee.application.GetEmployee;
import com.acme.salary.employee.application.RegisterEmployee;
import com.acme.salary.employee.application.ReviseSalary;
import com.acme.salary.employee.persistence.EmployeeRepository;
import org.hibernate.cfg.AvailableSettings;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@DirtiesContext
@Import(EmployeeJpaIntegrationTest.SqlInspection.class)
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

    @Autowired
    private RegisterEmployee registerEmployee;
    @Autowired
    private ReviseSalary reviseSalary;
    @Autowired
    private SqlCapture capture;

    @Test
    void registrationInsertsWithoutMergeAndRevisionFlushesVersionBeforeHistory() {
        capture.statements.clear();
        var original = registerEmployee.register(new RegisterEmployee.Registration(
                "JPA-SQL", "SQL employee", "IN", "ENG", "INR", "0.01"), "hr1");
        assertThat(original.version()).isEqualTo(1);
        assertThat(capture.statements.stream().filter(sql -> sql.startsWith("insert into employee ")))
                .hasSize(1);
        assertThat(capture.statements.stream().filter(sql -> sql.contains("from employee "))).isEmpty();

        capture.statements.clear();
        var revised = reviseSalary.revise(new ReviseSalary.Command(
                original.id(), "99999999999999.99", "Exact salary", 1), "hr2");
        assertThat(revised.version()).isEqualTo(2);
        assertThat(revised.salary().minorUnits()).isEqualTo(9_999_999_999_999_999L);
        assertThat(capture.statements.stream().filter(sql -> sql.contains("from employee "))).hasSize(1);
        assertThat(capture.statements.stream().filter(sql -> sql.startsWith("update employee ")))
                .singleElement().satisfies(sql -> assertThat(sql).contains("where id=? and version=?"));
        var row = jdbc.queryForMap("""
                SELECT e.version, e.updated_at, h.new_salary_minor, h.changed_at
                FROM employee e JOIN salary_change h ON e.id = h.employee_id AND e.version = h.version
                WHERE e.id = ?
                """, original.id().toString());
        assertThat(((Number) row.get("version")).intValue()).isEqualTo(2);
        assertThat(((Number) row.get("new_salary_minor")).longValue()).isEqualTo(revised.salary().minorUnits());
        assertThat(row.get("updated_at")).isEqualTo(revised.updatedAt().toString()).isEqualTo(row.get("changed_at"));
    }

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
    @TestConfiguration(proxyBeanMethods = false)
    static class SqlInspection {
        @Bean
        SqlCapture sqlCapture() {
            return new SqlCapture();
        }

        @Bean
        HibernatePropertiesCustomizer inspectEmployeeSql(SqlCapture capture) {
            return properties -> properties.put(AvailableSettings.STATEMENT_INSPECTOR, capture);
        }
    }

    static class SqlCapture implements StatementInspector {
        final List<String> statements = new ArrayList<>();

        @Override
        public String inspect(String sql) {
            statements.add(sql);
            return sql;
        }
    }
}
