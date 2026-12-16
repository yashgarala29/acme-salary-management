package com.acme.salary.authentication;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import com.acme.salary.SalaryManagementApplication;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.json.JsonParserFactory;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountProvisioningIntegrationTest {

    private static final String LEGACY_HR1_HASH = "$2b$12$D3D3dpwrbQUoAWyNsKgV7u0blREMziicHZsFquKb/p1wjj3c0mDbm";
    private static final String LEGACY_HR2_HASH = "$2b$12$z6RNvLc9nK5hOIn4nV0yuOq/jc28RiJoj2oWoOi5AMHNRpolRgC86";
    private static final String LEGACY_HR3_HASH = "$2b$12$Plc8OfxrGGxk8rZd3J/7FOE5TQFuUzTXW9Hghmfujv8dNzl6Mgsyy";

    private final HttpClient http = HttpClient.newHttpClient();
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);

    @Test
    void freshDefaultStartupProvisionsNoDemoAccounts(@TempDir Path dir) throws Exception {
        Path db = dir.resolve("default-empty.db");

        try (var context = startWebApp(db)) {
            JdbcTemplate jdbc = context.getBean(JdbcTemplate.class);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM app_user", Integer.class)).isZero();

            int port = portOf(context);
            assertThat(login(port, "hr1", "Abc@123").statusCode()).isEqualTo(401);
            assertThat(login(port, "hr2", "Abc@123").statusCode()).isEqualTo(401);
            assertThat(login(port, "hr3", "Abc@123").statusCode()).isEqualTo(401);
        }
    }

    @Test
    void explicitDemoConfigurationProvisionsDemoAccountsAndAllowsAccess(@TempDir Path dir) throws Exception {
        Path db = dir.resolve("demo-accounts.db");

        try (var context = startWebApp(db, "--spring.profiles.active=demo")) {
            JdbcTemplate jdbc = context.getBean(JdbcTemplate.class);
            assertThat(jdbc.queryForList("SELECT username FROM app_user ORDER BY username", String.class))
                    .containsExactly("hr1", "hr2", "hr3");

            int port = portOf(context);
            var loginResponse = login(port, "hr1", "Abc@123");
            assertThat(loginResponse.statusCode()).isEqualTo(200);
            String token = accessToken(loginResponse);

            var catalogs = send(bearerRequest(port, "/api/v1/catalogs", token).GET().build());
            assertThat(catalogs.statusCode()).isEqualTo(200);
        }
    }

    @Test
    void productionConfigurationProvisionsExternalReviewerAndSkipsDemoData(@TempDir Path dir) throws Exception {
        Path db = dir.resolve("prod-reviewer.db");
        String reviewerPassword = "Reviewer!Strong#Password";
        String reviewerHash = encoder.encode(reviewerPassword);

        try (var context = startWebApp(
                db,
                "--spring.profiles.active=prod",
                "--acme.security.reviewer.username=reviewer",
                "--acme.security.reviewer.password-hash=" + reviewerHash)) {
            JdbcTemplate jdbc = context.getBean(JdbcTemplate.class);
            assertThat(jdbc.queryForList("SELECT username FROM app_user", String.class))
                    .containsExactly("reviewer");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM employee", Integer.class)).isZero();

            int port = portOf(context);
            assertThat(login(port, "hr1", "Abc@123").statusCode()).isEqualTo(401);

            var loginResponse = login(port, "reviewer", reviewerPassword);
            assertThat(loginResponse.statusCode()).isEqualTo(200);
            String token = accessToken(loginResponse);

            var session = send(bearerRequest(port, "/api/v1/session", token).GET().build());
            assertThat(session.statusCode()).isEqualTo(200);
            assertThat(JsonParserFactory.getJsonParser().parseMap(session.body()))
                    .containsEntry("actor", "reviewer");

            var created = send(bearerRequest(port, "/api/v1/employees", token)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("""
                            {"employeeCode":"EMP-100","displayName":"Reviewer Check","country":"IN",
                             "department":"ENG","currency":"INR","annualAmount":"900000.00"}
                            """))
                    .build());
            assertThat(created.statusCode()).isEqualTo(201);
        }
    }

    @Test
    void incompleteOrInvalidReviewerConfigurationFailsStartupSafely(@TempDir Path dir) {
        Path incompleteDb = dir.resolve("incomplete-reviewer.db");
        assertThatThrownBy(() -> startWebApp(
                incompleteDb,
                "--spring.profiles.active=prod",
                "--acme.security.reviewer.username=reviewer"))
                .isInstanceOf(BeanCreationException.class)
                .hasRootCauseInstanceOf(IllegalStateException.class);

        Path plaintextDb = dir.resolve("plaintext-reviewer.db");
        String badSecret = "PlainTextNotBcryptSecret";
        assertThatThrownBy(() -> startWebApp(
                plaintextDb,
                "--spring.profiles.active=prod",
                "--acme.security.reviewer.username=reviewer",
                "--acme.security.reviewer.password-hash=" + badSecret))
                .isInstanceOf(BeanCreationException.class)
                .satisfies(ex -> assertThat(ex.toString()).doesNotContain(badSecret));

        Path demoInProdDb = dir.resolve("demo-in-prod.db");
        assertThatThrownBy(() -> startWebApp(
                demoInProdDb,
                "--spring.profiles.active=demo,prod"))
                .isInstanceOf(BeanCreationException.class)
                .hasRootCauseInstanceOf(IllegalStateException.class);
    }

    @Test
    void repeatedStartupDoesNotOverwriteManuallyUpdatedAccountPasswords(@TempDir Path dir) throws Exception {
        Path db = dir.resolve("preserve-passwords.db");
        String initialPassword = "InitialReviewerPassword#1";
        String rotatedPassword = "RotatedManualPassword#2";
        String initialHash = encoder.encode(initialPassword);
        String rotatedHash = encoder.encode(rotatedPassword);

        try (var firstBoot = startWebApp(
                db,
                "--spring.profiles.active=prod",
                "--acme.security.reviewer.username=reviewer",
                "--acme.security.reviewer.password-hash=" + initialHash)) {
            JdbcTemplate jdbc = firstBoot.getBean(JdbcTemplate.class);
            jdbc.update("UPDATE app_user SET password_hash = ? WHERE username = ?", rotatedHash, "reviewer");
        }

        try (var secondBoot = startWebApp(
                db,
                "--spring.profiles.active=prod",
                "--acme.security.reviewer.username=reviewer",
                "--acme.security.reviewer.password-hash=" + initialHash)) {
            int port = portOf(secondBoot);
            assertThat(login(port, "reviewer", initialPassword).statusCode()).isEqualTo(401);
            assertThat(login(port, "reviewer", rotatedPassword).statusCode()).isEqualTo(200);
        }
    }

    @Test
    void upgradesLegacyDatabaseWithHistoricalRepeatableDemoMigrationSafely(@TempDir Path dir) throws Exception {
        Path legacyDb = dir.resolve("legacy-upgraded.db");
        Path legacyMigrations = dir.resolve("legacy-migrations");
        prepareLegacyDatabase(legacyDb, legacyMigrations);

        String rotatedHr2Password = "RotatedHr2Password!2026";
        String customAccountPassword = "CustomAdminPassword!2026";
        String reviewerPassword = "ExternalReviewer!2026";

        var legacyDataSource = new DriverManagerDataSource("jdbc:sqlite:" + legacyDb.toString().replace('\\', '/'));
        var legacyJdbc = new JdbcTemplate(legacyDataSource);
        legacyJdbc.update("UPDATE app_user SET password_hash = ? WHERE username = ?",
                encoder.encode(rotatedHr2Password), "hr2");
        legacyJdbc.update("INSERT INTO app_user (username, password_hash) VALUES (?, ?)",
                "custom.admin", encoder.encode(customAccountPassword));
        legacyJdbc.update("""
                INSERT INTO employee (id, employee_code, display_name, country_code, department_code,
                    currency, annual_salary_minor, version, created_at, updated_at)
                VALUES ('11111111-1111-1111-1111-111111111111', 'LEGACY-1', 'Legacy User', 'IN', 'ENG',
                    'INR', 60000000, 1, '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z')
                """);
        legacyJdbc.update("""
                INSERT INTO salary_change (employee_id, version, previous_salary_minor, new_salary_minor,
                    currency, reason, changed_by, changed_at)
                VALUES ('11111111-1111-1111-1111-111111111111', 1, NULL, 60000000,
                    'INR', 'Starting salary', 'hr1', '2026-01-01T00:00:00Z')
                """);

        try (var upgraded = startWebApp(
                legacyDb,
                "--spring.profiles.active=prod",
                "--acme.security.reviewer.username=reviewer",
                "--acme.security.reviewer.password-hash=" + encoder.encode(reviewerPassword))) {
            JdbcTemplate jdbc = upgraded.getBean(JdbcTemplate.class);
            List<String> users = jdbc.queryForList("SELECT username FROM app_user ORDER BY username", String.class);
            assertThat(users).containsExactly("custom.admin", "hr2", "reviewer");

            assertThat(jdbc.queryForObject("SELECT changed_by FROM salary_change WHERE employee_id = ?",
                    String.class, "11111111-1111-1111-1111-111111111111")).isEqualTo("hr1");

            int port = portOf(upgraded);
            assertThat(login(port, "hr1", "Abc@123").statusCode()).isEqualTo(401);
            assertThat(login(port, "hr3", "Abc@123").statusCode()).isEqualTo(401);
            assertThat(login(port, "hr2", rotatedHr2Password).statusCode()).isEqualTo(200);
            assertThat(login(port, "custom.admin", customAccountPassword).statusCode()).isEqualTo(200);
            assertThat(login(port, "reviewer", reviewerPassword).statusCode()).isEqualTo(200);
        }
    }

    @Test
    void employeeSeedCommandContinuesToWorkAlongsideIsolatedAccountProvisioning(@TempDir Path dir) {
        Path demoDb = dir.resolve("cli-seed-demo.db");
        var app = new SpringApplication(SalaryManagementApplication.class);
        app.setWebApplicationType(WebApplicationType.NONE);
        try (var context = app.run(
                "--spring.profiles.active=demo,seed",
                "--spring.main.web-application-type=none",
                "--ACME_DB_PATH=" + demoDb.toString().replace('\\', '/'))) {
            JdbcTemplate jdbc = context.getBean(JdbcTemplate.class);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM employee", Integer.class)).isEqualTo(10_000);
            assertThat(jdbc.queryForList("SELECT username FROM app_user ORDER BY username", String.class))
                    .containsExactly("hr1", "hr2", "hr3");
        }
    }

    private static void prepareLegacyDatabase(Path db, Path migrationDir) throws IOException {
        Files.createDirectories(migrationDir);
        for (String migration : List.of(
                "V1__create_app_user.sql",
                "V2__create_employee_and_salary_history.sql",
                "V3__index_employee_directory.sql")) {
            try (InputStream in = new ClassPathResource("db/migration/" + migration).getInputStream()) {
                Files.write(migrationDir.resolve(migration), in.readAllBytes());
            }
        }
        String legacyRepeatable = """
                INSERT INTO app_user (username, password_hash)
                VALUES
                    ('hr1', '%s'),
                    ('hr2', '%s'),
                    ('hr3', '%s')
                ON CONFLICT (username) DO UPDATE
                SET password_hash = excluded.password_hash;
                """.formatted(LEGACY_HR1_HASH, LEGACY_HR2_HASH, LEGACY_HR3_HASH);
        Files.writeString(migrationDir.resolve("R__seed_demo_hr_accounts.sql"),
                legacyRepeatable, StandardCharsets.UTF_8);

        Flyway.configure()
                .dataSource("jdbc:sqlite:" + db.toString().replace('\\', '/'), null, null)
                .locations("filesystem:" + migrationDir.toAbsolutePath())
                .load()
                .migrate();
    }

    private static ConfigurableApplicationContext startWebApp(Path db, String... extraArgs) {
        String[] baseArgs = {
                "--server.port=0",
                "--acme.seed.on-startup=false",
                "--ACME_DB_PATH=" + db.toString().replace('\\', '/')
        };
        String[] allArgs = new String[baseArgs.length + extraArgs.length];
        System.arraycopy(baseArgs, 0, allArgs, 0, baseArgs.length);
        System.arraycopy(extraArgs, 0, allArgs, baseArgs.length, extraArgs.length);
        return SpringApplication.run(SalaryManagementApplication.class, allArgs);
    }

    private static int portOf(ConfigurableApplicationContext context) {
        return ((WebServerApplicationContext) context).getWebServer().getPort();
    }

    private HttpResponse<String> login(int port, String username, String password) throws Exception {
        String body = "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}";
        return send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/auth/login"))
                .timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build());
    }

    private static HttpRequest.Builder bearerRequest(int port, String path, String token) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(5))
                .header("Authorization", "Bearer " + token);
    }

    private HttpResponse<String> send(HttpRequest request) throws Exception {
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static String accessToken(HttpResponse<String> response) {
        Map<String, Object> map = JsonParserFactory.getJsonParser().parseMap(response.body());
        return (String) map.get("accessToken");
    }
}
