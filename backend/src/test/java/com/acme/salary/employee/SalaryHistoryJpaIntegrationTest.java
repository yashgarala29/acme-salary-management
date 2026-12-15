package com.acme.salary.employee;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.acme.salary.employee.application.GetSalaryHistory;
import com.acme.salary.employee.application.RegisterEmployee;
import com.acme.salary.employee.application.ReviseSalary;
import com.acme.salary.employee.domain.AnnualSalary;
import com.acme.salary.employee.domain.Employee;
import com.acme.salary.employee.persistence.SalaryChangeEntity;
import com.acme.salary.employee.persistence.SalaryChangeId;
import com.acme.salary.employee.persistence.SalaryHistoryRepository;
import jakarta.persistence.EntityManager;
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
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@DirtiesContext
@Import(SalaryHistoryJpaIntegrationTest.SqlInspection.class)
class SalaryHistoryJpaIntegrationTest {

    @TempDir
    static Path directory;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("ACME_DB_PATH", () -> directory.resolve("salary-history-jpa.db").toString());
    }

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private RegisterEmployee registerEmployee;

    @Autowired
    private ReviseSalary reviseSalary;

    @Autowired
    private GetSalaryHistory getSalaryHistory;

    @Autowired
    private SalaryHistoryRepository history;

    @Autowired
    private SqlCapture capture;

    @Test
    void persistsOpeningAndRevisionHistoryWithInsertOnlySqlWithoutMergeSelects() {
        capture.statements.clear();
        var employee = registerEmployee.register(new RegisterEmployee.Registration(
                "HIST-JPA-1", "History Employee", "IN", "ENG", "INR", "600000.00"), "hr1");

        assertThat(capture.statements.stream().filter(sql -> sql.startsWith("insert into salary_change ")))
                .hasSize(1);
        assertThat(capture.statements.stream().filter(sql -> sql.contains("from salary_change "))).isEmpty();

        capture.statements.clear();
        var revised = reviseSalary.revise(new ReviseSalary.Command(
                employee.id(), "720000.00", "Annual review", 1), "hr2");

        assertThat(revised.version()).isEqualTo(2);
        assertThat(capture.statements.stream().filter(sql -> sql.startsWith("insert into salary_change ")))
                .hasSize(1);
        assertThat(capture.statements.stream().filter(sql -> sql.contains("from salary_change "))).isEmpty();

        var opened = entityManager.find(SalaryChangeEntity.class, new SalaryChangeId(employee.id().toString(), 1));
        var revision = entityManager.find(SalaryChangeEntity.class, new SalaryChangeId(employee.id().toString(), 2));
        assertThat(opened.getPreviousSalaryMinor()).isNull();
        assertThat(opened.getNewSalaryMinor()).isEqualTo(60_000_000L);
        assertThat(opened.getChangedBy()).isEqualTo("hr1");
        assertThat(revision.getPreviousSalaryMinor()).isEqualTo(60_000_000L);
        assertThat(revision.getNewSalaryMinor()).isEqualTo(72_000_000L);
        assertThat(revision.getChangedBy()).isEqualTo("hr2");
        assertThat(revision.getReason()).isEqualTo("Annual review");
    }

    @Test
    void rejectsDuplicateCompositePrimaryKeyAndLeavesExistingRecordUnchanged() {
        var employee = registerEmployee.register(new RegisterEmployee.Registration(
                "HIST-DUP-PK", "Duplicate PK", "US", "OPS", "USD", "100000.00"), "hr1");
        var duplicate = new Employee(employee.id(), employee.employeeCode(), employee.displayName(),
                employee.country(), employee.department(), AnnualSalary.parse("120000.00", "USD"),
                1, employee.createdAt(), employee.createdAt());

        assertThatThrownBy(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            history.insertOpeningSalary(duplicate, "hr2", "Overwrite attempt");
        })).isInstanceOf(DataAccessException.class)
                .hasMessageContaining("SQLITE_CONSTRAINT_PRIMARYKEY");

        var stored = entityManager.find(SalaryChangeEntity.class, new SalaryChangeId(employee.id().toString(), 1));
        assertThat(stored.getNewSalaryMinor()).isEqualTo(10_000_000L);
        assertThat(stored.getChangedBy()).isEqualTo("hr1");
        assertThat(stored.getReason()).isEqualTo("Starting salary");
    }

    @Test
    void readsExistingJdbcWrittenHistoryWithNanosecondTimestampsAndMaxSalary() {
        UUID id = UUID.randomUUID();
        String ts = "2026-03-04T05:06:07.123456789Z";
        jdbc.update("""
                INSERT INTO employee VALUES (?, 'HIST-JDBC-1', 'Existing', 'GB', 'ENG', 'GBP',
                                             9999999999999999, 2, ?, ?)
                """, id.toString(), ts, ts);
        jdbc.update("""
                INSERT INTO salary_change VALUES (?, 1, NULL, 5000000, 'GBP', 'Starting salary', 'hr1', ?)
                """, id.toString(), ts);
        jdbc.update("""
                INSERT INTO salary_change VALUES (?, 2, 5000000, 9999999999999999, 'GBP', 'Max cap', 'hr2', ?)
                """, id.toString(), ts);

        var opening = entityManager.find(SalaryChangeEntity.class, new SalaryChangeId(id.toString(), 1)).toDomain();
        var revision = entityManager.find(SalaryChangeEntity.class, new SalaryChangeId(id.toString(), 2)).toDomain();

        assertThat(opening.previousSalary()).isNull();
        assertThat(opening.newSalary().minorUnits()).isEqualTo(5_000_000L);
        assertThat(opening.changedAt()).isEqualTo(Instant.parse(ts));
        assertThat(revision.previousSalary().minorUnits()).isEqualTo(5_000_000L);
        assertThat(revision.newSalary().minorUnits()).isEqualTo(9_999_999_999_999_999L);
        assertThat(revision.changedAt()).isEqualTo(Instant.parse(ts));
    }

    @Test
    void paginatesInDatabaseWithoutDuplicateCountOrTempSortAndGuardsLargeOffsets() {
        var employee = registerEmployee.register(new RegisterEmployee.Registration(
                "HIST-SQL-PAGE", "Paged Employee", "IN", "ENG", "INR", "600000.00"), "hr1");
        for (int version = 2; version <= 15; version++) {
            reviseSalary.revise(new ReviseSalary.Command(
                    employee.id(), Integer.toString(600000 + version), "Review " + version, version - 1), "hr2");
        }

        capture.statements.clear();
        var middlePage = getSalaryHistory.get(employee.id(), "1", "5");
        assertThat(middlePage.items()).hasSize(5);
        assertThat(middlePage.totalElements()).isEqualTo(15);
        assertThat(middlePage.totalPages()).isEqualTo(3);

        List<String> pageSelects = capture.statements.stream()
                .filter(sql -> sql.contains("from salary_change ") && !sql.contains("count("))
                .toList();
        List<String> countSelects = capture.statements.stream()
                .filter(sql -> sql.contains("count(") && sql.contains("from salary_change "))
                .toList();
        assertThat(pageSelects).singleElement().satisfies(sql ->
                assertThat(sql).contains("where ").contains("employee_id=?").contains("order by ")
                        .contains("version desc").contains("limit ?").contains("offset ?"));
        assertThat(countSelects).hasSize(1);
        assertThat(capture.statements.stream().filter(sql -> sql.contains("from employee "))).hasSize(1);

        var plan = jdbc.queryForList(
                "EXPLAIN QUERY PLAN " + pageSelects.get(0),
                employee.id().toString(), 5, 5);
        assertThat(plan).singleElement().satisfies(row -> {
            String detail = (String) row.get("detail");
            assertThat(detail).contains("SEARCH").contains("sqlite_autoindex_salary_change_1");
            assertThat(detail).doesNotContain("TEMP B-TREE");
        });

        capture.statements.clear();
        var smallPage = getSalaryHistory.get(employee.id(), "0", "25");
        assertThat(smallPage.items()).hasSize(15);
        assertThat(smallPage.totalElements()).isEqualTo(15);
        assertThat(capture.statements.stream()
                .filter(sql -> sql.contains("count(") && sql.contains("from salary_change "))).isEmpty();

        capture.statements.clear();
        var largeOffset = getSalaryHistory.get(employee.id(), "2147483647", "100");
        assertThat(largeOffset.items()).isEmpty();
        assertThat(largeOffset.totalElements()).isEqualTo(15);
        assertThat(capture.statements.stream()
                .filter(sql -> sql.contains("from salary_change ") && !sql.contains("count("))).isEmpty();
        assertThat(capture.statements.stream()
                .filter(sql -> sql.contains("count(") && sql.contains("from salary_change "))).hasSize(1);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class SqlInspection {
        @Bean
        SqlCapture sqlCapture() {
            return new SqlCapture();
        }

        @Bean
        HibernatePropertiesCustomizer inspectSalaryHistorySql(SqlCapture capture) {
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
