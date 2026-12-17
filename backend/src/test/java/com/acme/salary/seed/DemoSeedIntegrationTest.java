package com.acme.salary.seed;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.acme.salary.SalaryManagementApplication;
import com.acme.salary.employee.application.GetEmployee;
import com.acme.salary.employee.application.GetSalaryHistory;
import com.acme.salary.employee.application.RegisterEmployee;
import com.acme.salary.employee.application.ReviseSalary;
import com.acme.salary.employee.domain.Employee;
import com.acme.salary.employee.persistence.EmployeeRepository;
import com.acme.salary.employee.persistence.SalaryHistoryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.web.context.reactive.ReactiveWebApplicationContext;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("demo")
@DirtiesContext
class DemoSeedIntegrationTest {

    @TempDir
    static Path databaseDirectory;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("ACME_DB_PATH", () -> databaseDirectory.resolve("seed-integration-demo.db").toString());
    }

    @Autowired
    private ApplicationContext applicationContext;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DemoEmployeeGenerator generator;

    @Autowired
    private DemoEmployeeSeeder seeder;

    @Autowired
    private RegisterEmployee registerEmployee;

    @Autowired
    private ReviseSalary reviseSalary;

    @Autowired
    private GetEmployee getEmployee;

    @Autowired
    private GetSalaryHistory getSalaryHistory;

    @Autowired
    private EmployeeRepository employees;

    @Autowired
    private SalaryHistoryRepository history;

    @BeforeEach
    void cleanTemporaryTables() {
        jdbc.update("DELETE FROM salary_change");
        jdbc.update("DELETE FROM employee");
    }

    @Test
    void testContextRegistersRunnerAndHonorsStartupDisableFlag() {
        assertThat(applicationContext.getBeansOfType(DemoSeedRunner.class)).hasSize(1);
        assertThat(count("employee")).isZero();
        assertThat(count("salary_change")).isZero();
    }

    @Test
    void startupAutoSeedPopulatesDemoEmployeesOnceAndIsIdempotentOnRestart(@TempDir Path startupDir) {
        String dbUrl = "jdbc:sqlite:" + startupDir.resolve("auto-seed.db").toString().replace('\\', '/');

        try (var firstBoot = runCli(
                "--acme.seed.on-startup=true",
                "--spring.datasource.url=" + dbUrl)) {
            var firstJdbc = firstBoot.getBean(org.springframework.jdbc.core.JdbcTemplate.class);
            assertThat(firstJdbc.queryForObject("SELECT COUNT(*) FROM employee", Integer.class))
                    .isEqualTo(10_000);
            assertThat(firstJdbc.queryForObject("SELECT COUNT(*) FROM salary_change", Integer.class))
                    .isEqualTo(10_000);
        }

        try (var secondBoot = runCli(
                "--spring.profiles.active=demo",
                "--acme.seed.on-startup=true",
                "--spring.datasource.url=" + dbUrl)) {
            var secondJdbc = secondBoot.getBean(org.springframework.jdbc.core.JdbcTemplate.class);
            assertThat(secondJdbc.queryForObject("SELECT COUNT(*) FROM employee", Integer.class))
                    .isEqualTo(10_000);
            assertThat(secondJdbc.queryForObject("SELECT COUNT(*) FROM salary_change", Integer.class))
                    .isEqualTo(10_000);
        }
    }

    @Test
    void startupAutoSeedSkipsWhenProductionProfileIsActive(@TempDir Path prodDir) {
        String dbUrl = "jdbc:sqlite:" + prodDir.resolve("prod-startup.db").toString().replace('\\', '/');

        try (var prodBoot = runCli(
                "--spring.profiles.active=prod",
                "--acme.seed.on-startup=true",
                "--spring.datasource.url=" + dbUrl)) {
            var prodJdbc = prodBoot.getBean(org.springframework.jdbc.core.JdbcTemplate.class);
            assertThat(prodJdbc.queryForObject("SELECT COUNT(*) FROM employee", Integer.class)).isZero();
            assertThat(prodJdbc.queryForObject("SELECT COUNT(*) FROM salary_change", Integer.class)).isZero();
        }
    }

    @Test
    void testACleanSeedInsertsTenThousandEmployeesAndMatchingOpeningHistories() {
        DemoSeedResult result = seeder.seed();

        assertThat(result.requestedEmployees()).isEqualTo(10_000);
        assertThat(result.insertedEmployees()).isEqualTo(10_000);
        assertThat(result.skippedEmployees()).isZero();
        assertThat(result.openingHistoryInserted()).isEqualTo(10_000);
        assertThat(result.totalDemoEmployees()).isEqualTo(10_000);

        assertThat(count("employee")).isEqualTo(10_000);
        assertThat(count("salary_change")).isEqualTo(10_000);
        assertThat(jdbc.queryForObject("SELECT COUNT(DISTINCT employee_code) FROM employee", Integer.class))
                .isEqualTo(10_000);
        assertThat(jdbc.queryForObject("SELECT COUNT(DISTINCT id) FROM employee", Integer.class))
                .isEqualTo(10_000);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM salary_change h
                LEFT JOIN employee e ON e.id = h.employee_id
                WHERE e.id IS NULL
                """, Integer.class)).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM employee e
                JOIN salary_change h ON h.employee_id = e.id AND h.version = 1
                WHERE e.version = 1
                  AND h.previous_salary_minor IS NULL
                  AND h.new_salary_minor = e.annual_salary_minor
                  AND h.currency = e.currency
                  AND h.reason = 'Starting salary'
                  AND h.changed_by = CASE CAST(substr(e.employee_code, 6) AS INTEGER) % 40
                      WHEN 39 THEN 'hr2' WHEN 0 THEN 'hr3' ELSE 'hr1' END
                  AND h.changed_at = e.created_at
                """, Integer.class)).isEqualTo(10_000);
        assertThat(jdbc.queryForList("""
                SELECT changed_by || ':' || COUNT(*) FROM salary_change
                WHERE version = 1 GROUP BY changed_by ORDER BY changed_by
                """, String.class)).containsExactly("hr1:9500", "hr2:250", "hr3:250");
    }

    @Test
    void seedScriptCreatesThreeSharedPasswordAccountsAndPreservesExistingCredentials() {
        jdbc.update("DELETE FROM app_user");
        var subset = generator.generateAll().subList(0, 40);
        seeder.seed(subset);
        assertThat(jdbc.queryForList("SELECT username FROM app_user ORDER BY username", String.class))
                .containsExactly("hr1", "hr2", "hr3");
        var passwords = new BCryptPasswordEncoder(4);
        for (String username : List.of("hr1", "hr2", "hr3")) {
            String hash = jdbc.queryForObject("SELECT password_hash FROM app_user WHERE username = ?",
                    String.class, username);
            assertThat(passwords.matches("Abc@123", hash)).isTrue();
        }

        String rotated = passwords.encode("RotatedLocalPassword!2");
        jdbc.update("UPDATE app_user SET password_hash = ? WHERE username = 'hr2'", rotated);
        seeder.seed(subset);
        assertThat(jdbc.queryForObject("SELECT password_hash FROM app_user WHERE username = 'hr2'", String.class))
                .isEqualTo(rotated);
        assertThat(count("app_user")).isEqualTo(3);
    }

    @Test
    void rerunBackfillsOnlyLegacySyntheticOpeningActorsAndPreservesRealHrHistory() {
        var subset = generator.generateAll().subList(0, 80);
        seeder.seed(subset);
        jdbc.update("UPDATE salary_change SET changed_by = 'demo-seeder' WHERE version = 1");
        jdbc.update("UPDATE salary_change SET changed_by = 'reviewer' WHERE employee_id = ? AND version = 1",
                subset.get(0).id().toString());
        var employee = subset.get(39);
        var revised = reviseSalary.revise(new ReviseSalary.Command(employee.id(),
                Long.toString(employee.salary().minorUnits() / 100 + 1000), "Real HR revision", 1), "hr2");

        seeder.seed(subset);
        assertThat(jdbc.queryForList("""
                SELECT changed_by || ':' || COUNT(*) FROM salary_change
                WHERE version = 1 GROUP BY changed_by ORDER BY changed_by
                """, String.class)).containsExactly("hr1:75", "hr2:2", "hr3:2", "reviewer:1");
        assertThat(getEmployee.get(employee.id())).isEqualTo(revised);
        assertThat(getSalaryHistory.get(employee.id(), "0", "10").items().get(0).changedBy()).isEqualTo("hr2");
        assertThat(count("salary_change")).isEqualTo(81);
    }

    @Test
    void failedSeedRollsBackAccountCreationAlongsideEmployeeAndHistoryInserts() {
        jdbc.update("DELETE FROM app_user");
        jdbc.execute("""
                CREATE TRIGGER fail_seed_account_transaction BEFORE INSERT ON employee
                WHEN NEW.employee_code = 'DEMO-00002'
                BEGIN SELECT RAISE(ABORT, 'forced account seed rollback'); END
                """);
        try {
            assertThatThrownBy(() -> seeder.seed(generator.generateAll().subList(0, 40)))
                    .isInstanceOf(RuntimeException.class);
            assertThat(count("app_user")).isZero();
            assertThat(count("employee")).isZero();
            assertThat(count("salary_change")).isZero();
        } finally {
            jdbc.execute("DROP TRIGGER fail_seed_account_transaction");
        }
    }

    @Test
    void testBRepeatExecutionIsIdempotentWithZeroNewInserts() {
        DemoSeedResult first = seeder.seed();
        DemoSeedResult second = seeder.seed();

        assertThat(first.insertedEmployees()).isEqualTo(10_000);
        assertThat(second.insertedEmployees()).isZero();
        assertThat(second.skippedEmployees()).isEqualTo(10_000);
        assertThat(second.openingHistoryInserted()).isZero();
        assertThat(second.totalDemoEmployees()).isEqualTo(10_000);

        assertThat(count("employee")).isEqualTo(10_000);
        assertThat(count("salary_change")).isEqualTo(10_000);
    }

    @Test
    void testCPreservesExistingSalaryRevisionsOnRerun() {
        seeder.seed();
        UUID id = DemoEmployeeGenerator.deterministicUuid("DEMO-00001");
        Employee beforeRevision = getEmployee.get(id);
        long revisedMinor = beforeRevision.salary().minorUnits() + 100_000L;
        String revisedAmount = "%d.%02d".formatted(revisedMinor / 100L, revisedMinor % 100L);

        Employee revised = reviseSalary.revise(
                new ReviseSalary.Command(id, revisedAmount, "Annual review", 1), "hr1");

        DemoSeedResult rerun = seeder.seed();
        assertThat(rerun.insertedEmployees()).isZero();
        assertThat(rerun.skippedEmployees()).isEqualTo(10_000);

        Employee afterRerun = getEmployee.get(id);
        assertThat(afterRerun.version()).isEqualTo(2);
        assertThat(afterRerun.salary()).isEqualTo(revised.salary());
        assertThat(count("employee")).isEqualTo(10_000);
        assertThat(count("salary_change")).isEqualTo(10_001);
        assertThat(getSalaryHistory.get(id, "0", "10").totalElements()).isEqualTo(2);
    }

    @Test
    void testDPreservesManuallyRegisteredEmployeesAndCompletesPartialSeed() {
        Employee manual = registerEmployee.register(new RegisterEmployee.Registration(
                "EMP-MANUAL-1", "Manual Employee", "IN", "ENG", "INR", "850000.00"), "hr1");

        List<Employee> subset = generator.generateAll().subList(0, 25);
        DemoSeedResult partial = seeder.seed(subset.subList(0, 10));
        assertThat(partial.insertedEmployees()).isEqualTo(10);

        DemoSeedResult completed = seeder.seed(subset);
        assertThat(completed.insertedEmployees()).isEqualTo(15);
        assertThat(completed.skippedEmployees()).isEqualTo(10);
        assertThat(count("employee")).isEqualTo(26);
        assertThat(count("salary_change")).isEqualTo(26);
        assertThat(getEmployee.get(manual.id())).isEqualTo(manual);
    }

    @Test
    void testEIdentityAndConsistencyConflictsFailAndRollBack() {
        List<Employee> subset = generator.generateAll().subList(0, 20);
        Employee conflictTarget = subset.get(5);

        // Case 1: expected demo code exists with a different UUID
        jdbc.update("""
                INSERT INTO employee VALUES (?, ?, 'Wrong UUID', 'IN', 'ENG', 'INR',
                                             70000000, 1, '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z')
                """, UUID.randomUUID().toString(), conflictTarget.employeeCode());
        assertThatThrownBy(() -> seeder.seed(subset))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(conflictTarget.employeeCode());
        assertThat(count("employee")).isEqualTo(1);
        assertThat(count("salary_change")).isZero();

        // Case 2: deterministic demo UUID belongs to an unexpected employee code
        cleanTemporaryTables();
        jdbc.update("""
                INSERT INTO employee VALUES (?, 'UNEXPECTED-1', 'Wrong Code', 'IN', 'ENG', 'INR',
                                             70000000, 1, '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z')
                """, conflictTarget.id().toString());
        assertThatThrownBy(() -> seeder.seed(subset))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(conflictTarget.id().toString());
        assertThat(count("employee")).isEqualTo(1);

        // Case 3: matching employee without opening salary history fails safely
        cleanTemporaryTables();
        jdbc.update("""
                INSERT INTO employee VALUES (?, ?, ?, 'IN', 'ENG', 'INR',
                                             70000000, 1, '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z')
                """, conflictTarget.id().toString(), conflictTarget.employeeCode(), conflictTarget.displayName());
        assertThatThrownBy(() -> seeder.seed(subset))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("opening salary history");
        assertThat(count("employee")).isEqualTo(1);
    }

    @Test
    void testFMidExecutionBatchFailureRollsBackEarlierBatchesAndPreservesExistingData() {
        Employee manual = registerEmployee.register(new RegisterEmployee.Registration(
                "EMP-BEFORE-FAIL", "Existing", "US", "OPS", "USD", "90000.00"), "hr1");
        List<Employee> twoBatches = generator.generateAll().subList(0, 600);

        jdbc.execute("""
                CREATE TRIGGER fail_second_seed_batch BEFORE INSERT ON employee
                WHEN NEW.employee_code = 'DEMO-00550'
                BEGIN
                    SELECT RAISE(ABORT, 'forced mid-seed failure');
                END
                """);
        try {
            assertThatThrownBy(() -> seeder.seed(twoBatches)).isInstanceOf(RuntimeException.class);
            assertThat(count("employee")).isEqualTo(1);
            assertThat(count("salary_change")).isEqualTo(1);
            assertThat(getEmployee.get(manual.id())).isEqualTo(manual);
        } finally {
            jdbc.execute("DROP TRIGGER fail_second_seed_batch");
        }
    }

    @Test
    void testGSeededRecordsAreCompatibleWithJpaRepositoriesAndOptimisticLocking() {
        seeder.seed(generator.generateAll().subList(0, 10));
        UUID id = DemoEmployeeGenerator.deterministicUuid("DEMO-00003");
        Employee seeded = generator.generateAll().get(2);

        var entity = employees.findById(id).orElseThrow();
        assertThat(entity.toDomain()).isEqualTo(seeded);

        var historyPage = history.findByEmployeeIdOrderByVersionDesc(id.toString(), PageRequest.of(0, 10));
        assertThat(historyPage.getTotalElements()).isEqualTo(1);
        assertThat(historyPage.getContent().get(0).toDomain().previousSalary()).isNull();

        Employee revised = reviseSalary.revise(new ReviseSalary.Command(
                id, "1500000.50", "JPA optimistic check", 1), "hr2");
        assertThat(revised.version()).isEqualTo(2);
        assertThat(getSalaryHistory.get(id, "0", "10").totalElements()).isEqualTo(2);
    }

    @Test
    void concurrentSeedCallsSerializeViaImmediateTransactionsWithoutDuplicates() throws Exception {
        List<Employee> subset = generator.generateAll().subList(0, 200);
        var barrier = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            Callable<DemoSeedResult> task = () -> {
                barrier.await(5, TimeUnit.SECONDS);
                return seeder.seed(subset);
            };
            var firstFuture = pool.submit(task);
            var secondFuture = pool.submit(task);
            DemoSeedResult first = firstFuture.get(15, TimeUnit.SECONDS);
            DemoSeedResult second = secondFuture.get(15, TimeUnit.SECONDS);

            assertThat(first.insertedEmployees() + second.insertedEmployees()).isEqualTo(200);
            assertThat(count("employee")).isEqualTo(200);
            assertThat(count("salary_change")).isEqualTo(200);
        }
    }

    @Test
    void testHCliNonWebExecutionEnforcesEnvironmentGuardAndSeedsAndRerunsCleanly(@TempDir Path cliDir) {
        Path rejectedDefault = cliDir.resolve("salary-management.db");
        assertThatThrownBy(() -> runCli("--spring.profiles.active=seed",
                "--ACME_DB_PATH=" + rejectedDefault))
                .isInstanceOf(IllegalStateException.class);
        assertThat(Files.notExists(rejectedDefault)).isTrue();

        Path rejectedProd = cliDir.resolve("demo-prod-check.db");
        assertThatThrownBy(() -> runCli("--spring.profiles.active=demo,seed,prod",
                "--ACME_DB_PATH=" + rejectedProd))
                .isInstanceOf(IllegalStateException.class);
        assertThat(Files.notExists(rejectedProd)).isTrue();

        Path cliDemoDb = cliDir.resolve("cli-demo.db");
        try (ConfigurableApplicationContext first = runCli(
                "--spring.profiles.active=demo,seed",
                "--spring.main.web-application-type=none",
                "--ACME_DB_PATH=" + cliDemoDb)) {
            assertThat(first).isNotInstanceOf(WebServerApplicationContext.class);
            assertThat(first).isNotInstanceOf(ReactiveWebApplicationContext.class);
            JdbcTemplate cliJdbc = first.getBean(JdbcTemplate.class);
            assertThat(cliJdbc.queryForObject("SELECT COUNT(*) FROM employee", Integer.class)).isEqualTo(10_000);
            assertThat(cliJdbc.queryForObject("SELECT COUNT(*) FROM salary_change", Integer.class)).isEqualTo(10_000);
        }

        try (ConfigurableApplicationContext second = runCli(
                "--spring.profiles.active=demo,seed",
                "--spring.main.web-application-type=none",
                "--ACME_DB_PATH=" + cliDemoDb)) {
            JdbcTemplate cliJdbc = second.getBean(JdbcTemplate.class);
            assertThat(cliJdbc.queryForObject("SELECT COUNT(*) FROM employee", Integer.class)).isEqualTo(10_000);
            assertThat(cliJdbc.queryForObject("SELECT COUNT(*) FROM salary_change", Integer.class)).isEqualTo(10_000);
        }
    }

    private static ConfigurableApplicationContext runCli(String... args) {
        var app = new SpringApplication(SalaryManagementApplication.class);
        app.setWebApplicationType(WebApplicationType.NONE);
        return app.run(args);
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }
}
