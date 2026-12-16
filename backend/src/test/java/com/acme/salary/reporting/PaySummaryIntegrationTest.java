package com.acme.salary.reporting;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.acme.salary.authentication.application.AccessTokenIssuer;
import com.acme.salary.configuration.security.JwtProperties;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.json.JsonParserFactory;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext
@ExtendWith(OutputCaptureExtension.class)
class PaySummaryIntegrationTest {

    private static final String REPORT = "/api/v1/reports/pay-summary";
    private static final String EMPLOYEES = "/api/v1/employees";

    @TempDir
    static Path databaseDirectory;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("ACME_DB_PATH", () -> databaseDirectory.resolve("reports.db").toString());
    }

    @LocalServerPort
    private int port;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactions;
    @Autowired
    private HikariDataSource pool;
    @Autowired
    private AccessTokenIssuer tokens;
    @Autowired
    private JwtEncoder encoder;
    @Autowired
    private JwtProperties jwtProperties;
    @MockitoSpyBean
    private JdbcClient client;

    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeEach
    void clearOnlyThisTemporaryTestDatabase() {
        jdbc.update("DELETE FROM salary_change");
        jdbc.update("DELETE FROM employee");
        clearInvocations(client);
    }

    @Test
    void workedExampleReflectsCommittedRevisionAndIsolatesCurrencies() throws Exception {
        var first = register("REPORT-A", "IN", "ENG", "INR", "600000.00");
        register("REPORT-B", "IN", "ENG", "INR", "900000.00");
        var before = groups(report("?country=IN")).get(0);
        assertGroup(before, "INR", 2, "1500000.00", "600000.00", "750000.00", "900000.00");

        revise((String) first.get("id"), "720000.00", 1);
        var after = groups(report("?country=IN")).get(0);
        assertGroup(after, "INR", 2, "1620000.00", "720000.00", "810000.00", "900000.00");
        assertThat(new BigDecimal((String) after.get("totalAnnualPay"))
                .subtract(new BigDecimal((String) before.get("totalAnnualPay"))))
                .isEqualByComparingTo("120000.00");

        register("REPORT-USD", "IN", "OPS", "USD", "100000.00");
        register("REPORT-GBP", "GB", "SALES", "GBP", "80000.00");
        var all = groups(report(""));
        assertThat(all).extracting(row -> row.get("currency")).containsExactly("GBP", "INR", "USD");
        assertThat(all.get(1)).isEqualTo(after);
        assertGroup(all.get(2), "USD", 1, "100000.00", "100000.00", "100000.00", "100000.00");
    }

    @Test
    void fiveHistoricalRevisionsStillCountOneCurrentEmployee() throws Exception {
        var employee = register("REPORT-HISTORY", "US", "ENG", "GBP", "100.00");
        for (int version = 1; version <= 5; version++) {
            revise((String) employee.get("id"), Integer.toString(100 + version), version);
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM salary_change", Integer.class)).isEqualTo(6);
        assertGroup(groups(report("")).get(0), "GBP", 1, "105.00", "105.00", "105.00", "105.00");
    }

    @Test
    void roundsAverageOnceAndReturnsAmountsAsTwoDecimalJsonStrings() throws Exception {
        register("ROUND-A", "GB", "ENG", "GBP", "10.00");
        register("ROUND-B", "GB", "ENG", "GBP", "10.01");
        assertGroup(groups(report("")).get(0), "GBP", 2, "20.01", "10.00", "10.01", "10.01");
    }

    @Test
    void oneThousandMaximumSalariesProduceAnExactOverflowSafeHttpTotal() throws Exception {
        insertSyntheticEmployees(1000, true);
        assertGroup(groups(report("?currency=USD")).get(0), "USD", 1000,
                "99999999999999990.00", "99999999999999.99", "99999999999999.99", "99999999999999.99");
    }

    @ParameterizedTest
    @CsvSource({
            "'', 4, GBP;INR;USD, 400.00",
            "?country=IN, 2, INR;USD, 100.00",
            "?country=US, 1, USD, 300.00",
            "?country=GB, 1, GBP, NONE",
            "?department=ENG, 2, USD, 400.00",
            "?currency=USD, 2, USD, 400.00",
            "?country=IN&department=ENG, 1, USD, 100.00",
            "?country=IN&currency=USD, 1, USD, 100.00",
            "?department=ENG&currency=USD, 2, USD, 400.00",
            "?country=IN&department=ENG&currency=USD, 1, USD, 100.00"
    })
    void appliesEachFilterAndEveryCombinationUsingAnd(String query, int count, String currencies, String usdTotal)
            throws Exception {
        register("FILTER-A", "IN", "ENG", "USD", "100.00");
        register("FILTER-B", "IN", "OPS", "INR", "200.00");
        register("FILTER-C", "US", "ENG", "USD", "300.00");
        register("FILTER-D", "GB", "SALES", "GBP", "400.00");

        var result = groups(report(query));
        assertThat(result).extracting(row -> row.get("currency")).containsExactly((Object[]) currencies.split(";"));
        assertThat(result.stream().mapToLong(row -> ((Number) row.get("employeeCount")).longValue()).sum())
                .isEqualTo(count);
        for (var group : result) {
            switch ((String) group.get("currency")) {
                case "GBP" -> assertGroup(group, "GBP", 1, "400.00", "400.00", "400.00", "400.00");
                case "INR" -> assertGroup(group, "INR", 1, "200.00", "200.00", "200.00", "200.00");
                case "USD" -> {
                    if (usdTotal.equals("400.00")) {
                        assertGroup(group, "USD", 2, usdTotal, "100.00", "200.00", "300.00");
                    } else {
                        assertGroup(group, "USD", 1, usdTotal, usdTotal, usdTotal, usdTotal);
                    }
                }
                default -> throw new AssertionError("Unexpected currency");
            }
        }
    }

    @Test
    void emptyDatabaseAndValidUnmatchedFiltersReturnOnlyAnEmptyGroupsArray() throws Exception {
        assertThat(report("")).containsExactlyEntriesOf(Map.of("groups", List.of()));
        register("EMPTY-FILTER", "IN", "ENG", "INR", "0.01");
        assertThat(report("?country=GB&department=SALES&currency=USD"))
                .containsExactlyEntriesOf(Map.of("groups", List.of()));
    }

    @ParameterizedTest
    @CsvSource({
            "country=ZZ, country", "country=in, country", "country=%20IN%20, country", "country=, country",
            "currency=EUR, currency", "currency=usd, currency", "currency=%20USD%20, currency", "currency=, currency",
            "department=UNKNOWN, department", "department=eng, department", "department=%20ENG%20, department",
            "department=, department", "department=ENG%27%20OR%201%3D1--, department"
    })
    void invalidFiltersReturnFieldErrorsWithoutReadingCompensationData(String query, String field) throws Exception {
        var response = send(request(REPORT + "?" + query, hrToken()).GET().build());
        assertError(response, 400, "VALIDATION");
        assertThat(((Map<?, ?>) body(response).get("fieldErrors")).containsKey(field)).isTrue();
        verifyNoMoreInteractions(client);
    }

    @Test
    void failedRevisionLeavesTheLastCommittedSummaryUnchanged() throws Exception {
        var employee = register("REPORT-ROLLBACK", "IN", "ENG", "INR", "600000.00");
        String id = (String) employee.get("id");
        revise(id, "720000.00", 1);
        var committed = report("");
        jdbc.execute("""
                CREATE TRIGGER fail_report_revision BEFORE INSERT ON salary_change
                WHEN NEW.version = 3
                BEGIN
                    SELECT RAISE(ABORT, 'forced report revision failure');
                END
                """);
        try {
            var failed = send(post(EMPLOYEES + "/" + id + "/salary-revisions", """
                    {"annualAmount":"900000.00","reason":"Failed change","expectedVersion":2}
                    """));
            assertError(failed, 500, "INTERNAL_ERROR");
            assertThat(report("")).isEqualTo(committed);
            assertThat(jdbc.queryForObject("SELECT version FROM employee WHERE id = ?", Integer.class, id)).isEqualTo(2);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM salary_change", Integer.class)).isEqualTo(2);
        } finally {
            jdbc.execute("DROP TRIGGER fail_report_revision");
        }
    }

    @Test
    void requiresAnUnexpiredUnrevokedHrToken() throws Exception {
        assertError(send(request(REPORT, null).GET().build()), 401, "UNAUTHENTICATED");
        assertError(send(request(REPORT, "invalid-token").GET().build()), 401, "UNAUTHENTICATED");
        Instant now = Instant.now();
        var claims = JwtClaimsSet.builder().issuer(jwtProperties.issuer()).id(UUID.randomUUID().toString())
                .subject("hr1").issuedAt(now.minusSeconds(300)).expiresAt(now.minusSeconds(120))
                .claim("scope", jwtProperties.requiredScope()).build();
        String expired = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
        assertError(send(request(REPORT, expired).GET().build()), 401, "UNAUTHENTICATED");
        String viewer = tokens.issue("viewer", Set.of("viewer")).accessToken();
        assertError(send(request(REPORT, viewer).GET().build()), 403, "FORBIDDEN");
        String revoked = hrToken();
        assertThat(send(request("/api/v1/auth/logout", revoked)
                .POST(HttpRequest.BodyPublishers.noBody()).build()).statusCode()).isEqualTo(204);
        assertError(send(request(REPORT, revoked).GET().build()), 401, "UNAUTHENTICATED");
        verifyNoMoreInteractions(client);
    }

    @Test
    void infrastructureFailuresUseTheSanitizedErrorEnvelopeAndLogs(CapturedOutput output) throws Exception {
        doThrow(new DataAccessResourceFailureException("private SQL salary 123456.78"))
                .when(client).sql(startsWith("SELECT currency, annual_salary_minor"));
        var response = send(request(REPORT, hrToken()).GET().build());
        assertError(response, 500, "INTERNAL_ERROR");
        assertThat(response.body()).doesNotContain("private SQL", "123456.78", "SELECT");
        assertThat(output).contains("Database operation failed for GET /api/v1/reports/pay-summary")
                .doesNotContain("private SQL", "123456.78");
    }

    @Test
    void tenThousandRowsUseOneProjectionQueryAndReleaseResourcesForEveryFilterPlan() throws Exception {
        insertSyntheticEmployees(10_000, false);
        jdbc.execute("ANALYZE");
        var cases = List.of(
                new PlanCase("", Map.of()),
                new PlanCase("?country=IN", Map.of("country", "IN")),
                new PlanCase("?department=ENG", Map.of("department", "ENG")),
                new PlanCase("?currency=INR", Map.of("currency", "INR")),
                new PlanCase("?country=IN&department=ENG", Map.of("country", "IN", "department", "ENG")));
        for (var fixture : cases) {
            clearInvocations(client);
            var result = groups(report(fixture.query()));
            long count = result.stream().mapToLong(row -> ((Number) row.get("employeeCount")).longValue()).sum();
            assertThat(count).isPositive();
            if (fixture.parameters().isEmpty()) {
                assertThat(count).isEqualTo(10_000);
            }
            var captured = ArgumentCaptor.forClass(String.class);
            verify(client).sql(captured.capture());
            verifyNoMoreInteractions(client);
            String sql = captured.getValue();
            assertThat(sql).startsWith("SELECT currency, annual_salary_minor FROM employee")
                    .doesNotContain("salary_change", "SUM(", "AVG(", "SELECT *", " IN ", "'IN'", "'ENG'", "'INR'");
            assertThat(pool.getHikariPoolMXBean().getActiveConnections()).isZero();
            var plan = new NamedParameterJdbcTemplate(jdbc)
                    .queryForList("EXPLAIN QUERY PLAN " + sql, fixture.parameters());
            assertThat(plan).isNotEmpty();
            System.out.println("REPORT PLAN " + fixture.query() + " " + plan);
        }
    }

    private void insertSyntheticEmployees(int count, boolean maximumSalary) {
        new TransactionTemplate(transactions).executeWithoutResult(status -> jdbc.batchUpdate("""
                INSERT INTO employee (id, employee_code, display_name, country_code, department_code, currency,
                                      annual_salary_minor, version, created_at, updated_at)
                VALUES (?, ?, 'Synthetic report fixture', ?, ?, ?, ?, 1,
                        '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z')
                """, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement statement, int index) throws SQLException {
                statement.setString(1, new UUID(0, index + 1).toString());
                statement.setString(2, "REPORT-FIXTURE-" + index);
                statement.setString(3, maximumSalary ? "US" : new String[]{"IN", "US", "GB"}[index % 3]);
                statement.setString(4, new String[]{"ENG", "OPS", "SALES"}[(index / 3) % 3]);
                statement.setString(5, maximumSalary ? "USD" : new String[]{"INR", "USD", "GBP"}[(index / 9) % 3]);
                statement.setLong(6, maximumSalary ? 9_999_999_999_999_999L : 10_000L + index);
            }

            @Override
            public int getBatchSize() {
                return count;
            }
        }));
    }

    private Map<String, Object> register(String code, String country, String department, String currency, String amount)
            throws Exception {
        var response = send(post(EMPLOYEES, """
                {"employeeCode":"%s","displayName":"Report employee","country":"%s",
                 "department":"%s","currency":"%s","annualAmount":"%s"}
                """.formatted(code, country, department, currency, amount)));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        return body(response);
    }

    private void revise(String id, String amount, int version) throws Exception {
        var response = send(post(EMPLOYEES + "/" + id + "/salary-revisions", """
                {"annualAmount":"%s","reason":"Report acceptance review","expectedVersion":%d}
                """.formatted(amount, version)));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    }

    private Map<String, Object> report(String query) throws Exception {
        var response = send(request(REPORT + query, hrToken()).GET().build());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return body(response);
    }

    private HttpRequest post(String path, String json) {
        return request(path, hrToken()).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json)).build();
    }

    private HttpRequest.Builder request(String path, String token) {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(20));
        return token == null ? request : request.header("Authorization", "Bearer " + token);
    }

    private HttpResponse<String> send(HttpRequest request) throws Exception {
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private String hrToken() {
        return tokens.issue("hr1", Set.of(jwtProperties.requiredScope())).accessToken();
    }

    private static Map<String, Object> body(HttpResponse<String> response) {
        return JsonParserFactory.getJsonParser().parseMap(response.body());
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> groups(Map<String, Object> report) {
        assertThat(report).containsOnlyKeys("groups");
        return (List<Map<String, Object>>) report.get("groups");
    }

    private static void assertGroup(Map<String, Object> group, String currency, long count,
                                    String total, String minimum, String average, String maximum) {
        assertThat(group).containsOnlyKeys("currency", "employeeCount", "totalAnnualPay", "minAnnualPay",
                "averageAnnualPay", "maxAnnualPay");
        assertThat(group).containsEntry("currency", currency).containsEntry("totalAnnualPay", total)
                .containsEntry("minAnnualPay", minimum).containsEntry("averageAnnualPay", average)
                .containsEntry("maxAnnualPay", maximum);
        assertThat(group.get("employeeCount")).isInstanceOf(Number.class);
        assertThat(((Number) group.get("employeeCount")).longValue()).isEqualTo(count);
    }

    private static void assertError(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(body(response)).containsEntry("code", code);
    }

    private record PlanCase(String query, Map<String, String> parameters) {}
}
