package com.acme.salary.employee;

import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import javax.sql.DataSource;

import com.acme.salary.employee.application.GetEmployee;
import com.acme.salary.employee.application.GetSalaryHistory;
import com.acme.salary.employee.application.RegisterEmployee;
import com.acme.salary.employee.application.SearchEmployees;
import com.acme.salary.employee.persistence.DepartmentRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.flywaydb.core.Flyway;
import org.hibernate.Session;
import org.hibernate.cfg.AvailableSettings;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Import(DepartmentJpaIntegrationTest.SqlInspection.class)
@DirtiesContext
class DepartmentJpaIntegrationTest {

    private static final UUID EXISTING_EMPLOYEE = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final String DEPARTMENT_SQL = "select \\w+\\.code from department \\w+ where \\w+\\.code=\\? limit \\?";

    @TempDir
    static Path databaseDirectory;

    @DynamicPropertySource
    static void configureDatabase(DynamicPropertyRegistry registry) {
        registry.add("ACME_DB_PATH", () -> databasePath().toString());
    }

    @BeforeAll
    static void prepareDatabaseBeforeApplicationStartup() throws SQLException {
        String url = "jdbc:sqlite:" + databasePath();
        Flyway.configure().dataSource(url, null, null).target("3").load().migrate();
        try (var connection = DriverManager.getConnection(url); var statement = connection.createStatement()) {
            statement.execute("PRAGMA foreign_keys = ON");
            try (var employee = connection.prepareStatement("""
                    INSERT INTO employee (
                        id, employee_code, display_name, country_code, department_code, currency,
                        annual_salary_minor, version, created_at, updated_at
                    ) VALUES (?, 'EMP-EXISTING', 'Existing employee', 'IN', 'ENG', 'INR',
                              61000000, 1, '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z')
                    """);
                 var history = connection.prepareStatement("""
                    INSERT INTO salary_change (
                        employee_id, version, previous_salary_minor, new_salary_minor, currency,
                        reason, changed_by, changed_at
                    ) VALUES (?, 1, NULL, 61000000, 'INR', 'Starting salary', 'hr1', '2026-01-01T00:00:00Z')
                    """)) {
                employee.setString(1, EXISTING_EMPLOYEE.toString());
                employee.executeUpdate();
                history.setString(1, EXISTING_EMPLOYEE.toString());
                history.executeUpdate();
            }
        }
    }

    @Autowired
    private DepartmentRepository departments;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    private SqlCapture sqlCapture;

    @Autowired
    private GetEmployee getEmployee;

    @Autowired
    private GetSalaryHistory getSalaryHistory;

    @Autowired
    private RegisterEmployee registerEmployee;

    @Autowired
    private SearchEmployees searchEmployees;

    @Test
    void generatedExistenceQueryUsesTheCoveringPrimaryKeyIndex() {
        var statements = sqlCapture.record(() -> assertThat(departments.existsByCode("ENG")).isTrue());
        assertOneDepartmentQuery(statements);

        var plan = jdbc.queryForList("EXPLAIN QUERY PLAN " + statements.get(0), "ENG", 1);
        assertThat(plan).singleElement().satisfies(row ->
                assertThat((String) row.get("detail"))
                        .contains("SEARCH", "USING COVERING INDEX sqlite_autoindex_department_1 (code=?)"));
    }

    @Test
    void readsAnExistingV3DatabaseAndValidatesTheDirectoryFilterWithOneJpaQuery() {
        assertThat(jdbc.queryForList("""
                SELECT version FROM flyway_schema_history WHERE version IS NOT NULL ORDER BY installed_rank
                """, String.class)).containsExactly("1", "2", "3");
        assertThat(jdbc.queryForList("SELECT name FROM department ORDER BY code", String.class))
                .containsExactly("Engineering", "Operations", "Sales");
        assertThat(getEmployee.get(EXISTING_EMPLOYEE).salary().amount()).isEqualTo("610000.00");
        assertThat(getSalaryHistory.get(EXISTING_EMPLOYEE, null, null).items()).singleElement().satisfies(opening -> {
            assertThat(opening.previousSalary()).isNull();
            assertThat(opening.newSalary().amount()).isEqualTo("610000.00");
        });

        var statements = sqlCapture.record(() -> {
            var page = searchEmployees.search(new SearchEmployees.Request(
                    null, "IN", "ENG", null, null, null, "0", "1", null, null));
            assertThat(page.totalElements()).isEqualTo(1);
            assertThat(page.items()).singleElement().satisfies(employee ->
                    assertThat(employee.id()).isEqualTo(EXISTING_EMPLOYEE));
        });
        assertOneDepartmentQuery(statements);
    }

    @Test
    void registrationUsesOneJpaLookupAndSharesTheJdbcTransactionAndRollback() {
        assertThat(transactionManager).isInstanceOfSatisfying(JpaTransactionManager.class,
                manager -> assertThat(manager.getDataSource()).isSameAs(dataSource));
        assertThat(jdbc.getDataSource()).isSameAs(dataSource);
        var transaction = new TransactionTemplate(transactionManager);
        var statements = sqlCapture.record(() -> transaction.executeWithoutResult(status -> {
            var employee = registerEmployee.register(new RegisterEmployee.Registration(
                    "EMP-TX-ROLLBACK", "Transaction employee", "IN", "ENG", "INR", "720000.01"), "hr1");

            var jdbcConnection = DataSourceUtils.getConnection(dataSource);
            try {
                entityManager.unwrap(Session.class).doWork(connection ->
                        assertThat(connection).isSameAs(jdbcConnection));
            } finally {
                DataSourceUtils.releaseConnection(jdbcConnection, dataSource);
            }

            assertThat(jdbc.queryForObject("PRAGMA foreign_keys", Integer.class)).isEqualTo(1);
            assertThat(jdbc.queryForObject("PRAGMA journal_mode", String.class)).isEqualTo("wal");
            assertThat(jdbc.queryForObject("PRAGMA busy_timeout", Integer.class)).isEqualTo(5000);
            assertThat(jdbc.queryForObject(
                    "SELECT new_salary_minor FROM salary_change WHERE employee_id = ? AND version = 1",
                    Long.class, employee.id().toString())).isEqualTo(72_000_001L);
            status.setRollbackOnly();
        }));

        assertOneDepartmentQuery(statements);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM employee", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM salary_change", Integer.class)).isEqualTo(1);
    }

    private static Path databasePath() {
        return databaseDirectory.resolve("existing-v3.db");
    }

    private static void assertOneDepartmentQuery(List<String> statements) {
        assertThat(statements.stream().filter(sql -> sql.contains("from department ")).toList())
                .singleElement().satisfies(sql -> assertThat(sql).matches(DEPARTMENT_SQL));
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class SqlInspection {

        @Bean
        SqlCapture sqlCapture() {
            return new SqlCapture();
        }

        @Bean
        HibernatePropertiesCustomizer captureHibernateStatements(SqlCapture sqlCapture) {
            return properties -> properties.put(AvailableSettings.STATEMENT_INSPECTOR, sqlCapture);
        }
    }

    static class SqlCapture implements StatementInspector {

        private final ThreadLocal<List<String>> active = new ThreadLocal<>();

        List<String> record(Runnable task) {
            var statements = new ArrayList<String>();
            active.set(statements);
            try {
                task.run();
                return List.copyOf(statements);
            } finally {
                active.remove();
            }
        }

        @Override
        public String inspect(String sql) {
            var statements = active.get();
            if (statements != null) {
                statements.add(sql);
            }
            return sql;
        }
    }
}
