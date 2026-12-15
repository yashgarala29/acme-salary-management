package com.acme.salary.employee;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.acme.salary.authentication.application.AccessTokenIssuer;
import com.acme.salary.configuration.security.JwtProperties;
import com.acme.salary.employee.application.ReviseSalary;
import com.acme.salary.employee.application.StaleEmployeeVersionException;
import com.acme.salary.employee.persistence.EmployeeRepository;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.RepetitionInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.json.JsonParserFactory;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext
@ExtendWith(OutputCaptureExtension.class)
class SalaryRevisionIntegrationTest {

    private static final String EMPLOYEES = "/api/v1/employees";
    private static final long OPENING_PAY = 60_000_000L;
    private static final String HR_ONE = "hr1";
    private static final String HR_TWO = "hr2";

    @TempDir
    static Path databaseDirectory;

    @DynamicPropertySource
    static void configureDatabase(DynamicPropertyRegistry registry) {
        registry.add("ACME_DB_PATH", () -> databaseDirectory.resolve("salary-revision.db").toString());
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private EmployeeRepository employees;

    @Autowired
    private ReviseSalary reviseSalary;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private AccessTokenIssuer tokens;

    @Autowired
    private JwtProperties jwtProperties;

    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void revisesSalaryAndPreservesOpeningEntryAndServerControlledFields() throws Exception {
        var original = register("REV-ONE");
        String id = employeeId(original);
        var response = send(revision(id, hrToken(HR_TWO), """
                {"annualAmount":"720000.00","reason":"  Annual  review  ","expectedVersion":1,
                 "id":"spoofed","employeeCode":"SPOOF","displayName":"Spoofed","country":"GB",
                 "department":"OPS","currency":"USD","version":99,"createdAt":"spoofed","updatedAt":"spoofed",
                 "actor":"spoofed","changedBy":"spoofed"}
                """));
        var revised = success(response);
        assertThat(revised).containsEntry("annualAmount", "720000.00").containsEntry("version", 2);
        for (String field : List.of("id", "employeeCode", "displayName", "country", "department", "currency",
                "createdAt")) {
            assertThat(revised.get(field)).isEqualTo(original.get(field));
        }
        String revisedAt = (String) revised.get("updatedAt");
        assertThat(Instant.parse(revisedAt)).isAfterOrEqualTo(Instant.parse((String) original.get("updatedAt")));
        assertThat(detail(id)).isEqualTo(revised);
        assertThat(history(id)).containsExactly(opening(original),
                new History(2, OPENING_PAY, 72_000_000L, "INR", "Annual  review", HR_TWO, revisedAt));
    }

    @Test
    void chainsTwoRevisionsToTheImmediatelyPrecedingSalary() throws Exception {
        var original = register("REV-CHAIN");
        String id = employeeId(original);
        var second = success(send(revision(id, hrToken(HR_ONE), payload("720000", "First review", 1))));
        var third = success(send(revision(id, hrToken(HR_TWO), payload("850000", "Second review", 2))));

        assertThat(third).containsEntry("annualAmount", "850000.00").containsEntry("version", 3);
        assertThat(detail(id)).isEqualTo(third);
        assertThat(history(id)).containsExactly(opening(original),
                new History(2, OPENING_PAY, 72_000_000L, "INR", "First review", HR_ONE,
                        (String) second.get("updatedAt")),
                new History(3, 72_000_000L, 85_000_000L, "INR", "Second review", HR_TWO,
                        (String) third.get("updatedAt")));
    }

    @Test
    void staleChangesAndIdenticalRetriesLeaveBothEmployeeAndHistoryUnchanged() throws Exception {
        String id = employeeId(register("REV-STALE"));
        String token = hrToken(HR_ONE);
        String firstRequest = payload("720000", "First review", 1);
        var revised = success(send(revision(id, token, firstRequest)));
        var persistedHistory = history(id);

        for (String replay : List.of(firstRequest, payload("850000", "Competing review", 1))) {
            var conflict = send(revision(id, token, replay));
            assertError(conflict, 409, "STALE_VERSION");
            assertThat(body(conflict)).containsEntry("fieldErrors", Map.of());
        }
        assertThat(revised).containsEntry("annualAmount", "720000.00").containsEntry("version", 2);
        assertThat(detail(id)).isEqualTo(revised);
        assertThat(persistedHistory).hasSize(2);
        assertThat(history(id)).isEqualTo(persistedHistory);
    }

    @Test
    void hibernateVersionPredicateRejectsAStaleManagedEmployee() throws Exception {
        var original = register("REV-PREDICATE");
        UUID id = UUID.fromString(employeeId(original));
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            // Simulate a changed row after loading the managed version, on the same SQLite transaction.
            employees.findById(id).orElseThrow();
            jdbc.update("UPDATE employee SET version = version + 1 WHERE id = ?", id.toString());
            assertThatThrownBy(() -> reviseSalary.revise(
                    new ReviseSalary.Command(id, "800000", "Competing update", 1), HR_ONE))
                    .isInstanceOf(StaleEmployeeVersionException.class);
            status.setRollbackOnly();
        });
        assertThat(detail(id.toString())).isEqualTo(original);
        assertThat(history(id.toString())).containsExactly(opening(original));
    }

    @Test
    void rollsBackSalaryVersionTimestampAndHistoryWhenInsertFailsAfterUpdate(CapturedOutput output) throws Exception {
        var original = register("REV-ROLLBACK");
        String id = employeeId(original);
        jdbc.execute("""
                CREATE TRIGGER fail_revision_history BEFORE INSERT ON salary_change
                WHEN NEW.version = 2 AND EXISTS (
                    SELECT 1 FROM employee WHERE id = NEW.employee_id AND employee_code = 'REV-ROLLBACK'
                    AND version = NEW.version AND annual_salary_minor = NEW.new_salary_minor
                    AND updated_at = NEW.changed_at
                )
                BEGIN
                    SELECT RAISE(ABORT, 'forced revision history failure');
                END
                """);
        try {
            var response = send(revision(id, hrToken(HR_TWO), payload("720000.00", "Confidential reason", 1)));
            assertError(response, 500, "INTERNAL_ERROR");
            assertThat(response.body()).doesNotContain("forced revision history failure", "salary_change", "SQLITE");
            assertThat(detail(id)).isEqualTo(original);
            assertThat(history(id)).containsExactly(opening(original));
            assertThat(output).contains("Database operation failed for POST /api/v1/employees/{id}/salary-revisions (SQLiteException)")
                    .doesNotContain("forced revision history failure", "Confidential reason", "720000.00");
        } finally {
            jdbc.execute("DROP TRIGGER fail_revision_history");
        }
    }

    @RepeatedTest(5)
    void acceptsOneConcurrentRevisionAndRecordsOnlyTheWinner(RepetitionInfo repetition) throws Exception {
        var original = register("REV-RACE-" + repetition.getCurrentRepetition());
        String id = employeeId(original);
        var firstRequest = revision(id, hrToken(HR_ONE), payload("720000", "Annual review", 1));
        var secondRequest = revision(id, hrToken(HR_TWO), payload("800000", "Salary correction", 1));
        var start = new CyclicBarrier(2);
        try (var callers = Executors.newFixedThreadPool(2)) {
            var first = callers.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return send(firstRequest);
            });
            var second = callers.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return send(secondRequest);
            });
            var firstResponse = first.get(20, TimeUnit.SECONDS);
            var secondResponse = second.get(20, TimeUnit.SECONDS);
            assertThat(new int[]{firstResponse.statusCode(), secondResponse.statusCode()})
                    .containsExactlyInAnyOrder(200, 409);
            boolean firstWon = firstResponse.statusCode() == 200;
            var winner = success(firstWon ? firstResponse : secondResponse);
            assertError(firstWon ? secondResponse : firstResponse, 409, "STALE_VERSION");
            assertThat(winner).containsEntry("version", 2)
                    .containsEntry("annualAmount", firstWon ? "720000.00" : "800000.00");
            assertThat(detail(id)).isEqualTo(winner);
            assertThat(history(id)).containsExactly(opening(original),
                    new History(2, OPENING_PAY, firstWon ? 72_000_000L : 80_000_000L, "INR",
                            firstWon ? "Annual review" : "Salary correction", firstWon ? HR_ONE : HR_TWO,
                            (String) winner.get("updatedAt")));
        }
    }

    @Test
    void deniesUnauthorizedRevisionRequestsWithoutChangingEmployeeOrHistory() throws Exception {
        var original = register("REV-AUTH");
        String id = employeeId(original);
        String request = payload("720000", "Annual review", 1);
        assertError(send(revision(id, null, request)), 401, "UNAUTHENTICATED");
        assertError(send(revision(id, "invalid-token", request)), 401, "UNAUTHENTICATED");
        assertError(send(revision(id, tokens.issue("viewer", Set.of("viewer")).accessToken(), request)),
                403, "FORBIDDEN");

        assertThat(detail(id)).isEqualTo(original);
        assertThat(history(id)).containsExactly(opening(original));
    }

    @ParameterizedTest
    @CsvSource({
            "1, '{\"annualAmount\":720000,\"reason\":\"Review\",\"expectedVersion\":1}', annualAmount",
            "2, '{\"annualAmount\":\"600000.0\",\"reason\":\"Review\",\"expectedVersion\":1}', annualAmount",
            "3, '{\"annualAmount\":\"720000\",\"expectedVersion\":1}', reason",
            "4, '{\"annualAmount\":\"720000\",\"reason\":false,\"expectedVersion\":1}', reason",
            "5, '{\"annualAmount\":\"720000\",\"reason\":\"Review\"}', expectedVersion",
            "6, '{\"annualAmount\":\"720000\",\"reason\":\"Review\",\"expectedVersion\":1.0}', expectedVersion",
            "7, '{\"annualAmount\":\"720000\",\"reason\":\"Review\",\"expectedVersion\":\"1\"}', expectedVersion",
            "8, '{\"annualAmount\":\"720000\",\"reason\":\"Review\",\"expectedVersion\":2147483648}', expectedVersion"
    })
    void reportsFieldErrorsAndLeavesRevisionValidationFailuresUnchanged(int fixture, String payload, String field)
            throws Exception {
        var original = register("REV-VALIDATION-" + fixture);
        String id = employeeId(original);
        var response = send(revision(id, hrToken(HR_ONE), payload));

        assertError(response, 400, "VALIDATION");
        assertThat(((Map<?, ?>) body(response).get("fieldErrors")).get(field)).isInstanceOf(String.class);
        assertThat(detail(id)).isEqualTo(original);
        assertThat(history(id)).containsExactly(opening(original));
    }

    @Test
    void distinguishesMissingEmployeesAndMalformedIds() throws Exception {
        String validBody = payload("720000", "Annual review", 1);
        String token = hrToken(HR_ONE);
        assertError(send(revision("00000000-0000-0000-0000-000000000001", token, validBody)),
                404, "EMPLOYEE_NOT_FOUND");
        var malformed = send(revision("1-1-1-1-1", token, validBody));
        assertError(malformed, 400, "VALIDATION");
        assertThat(((Map<?, ?>) body(malformed).get("fieldErrors")).get("id")).isInstanceOf(String.class);
    }

    @Test
    void directorySalaryFiltersAndOrderingReflectCommittedRevisions() throws Exception {
        String revisedId = employeeId(register("REV-DIR-1"));
        String secondId = employeeId(register("REV-DIR-2"));
        String token = hrToken(HR_ONE);
        success(send(revision(revisedId, token, payload("720000", "Annual review", 1))));
        String query = "?q=rev-dir&currency=INR&sort=annualAmount&direction=DESC";

        var directory = success(send(request(EMPLOYEES + query, token).GET().build()));
        assertThat(itemIds(directory)).containsExactly(revisedId, secondId);
        var filtered = success(send(request(EMPLOYEES + query + "&minSalary=700000", token).GET().build()));
        assertThat(filtered).containsEntry("totalElements", 1);
        assertThat(itemIds(filtered)).containsExactly(revisedId);
    }

    private Map<String, Object> register(String employeeCode) throws Exception {
        var created = send(post(EMPLOYEES, hrToken(HR_ONE), """
                {"employeeCode":"%s","displayName":"Yash Garala","country":"IN","department":"ENG",
                 "currency":"INR","annualAmount":"600000.00"}
                """.formatted(employeeCode)));
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        return body(created);
    }

    private Map<String, Object> detail(String id) throws Exception {
        return success(send(request(EMPLOYEES + "/" + id, hrToken(HR_ONE)).GET().build()));
    }

    private HttpRequest revision(String id, String token, String json) {
        return post(EMPLOYEES + "/" + id + "/salary-revisions", token, json);
    }

    private HttpRequest post(String path, String token, String json) {
        return request(path, token).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json)).build();
    }

    private HttpRequest.Builder request(String path, String token) {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(10));
        return token == null ? request : request.header("Authorization", "Bearer " + token);
    }

    private HttpResponse<String> send(HttpRequest request) throws Exception {
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private String hrToken(String actor) {
        return tokens.issue(actor, Set.of(jwtProperties.requiredScope())).accessToken();
    }

    private List<History> history(String employeeId) {
        return jdbc.query("""
                SELECT version, previous_salary_minor, new_salary_minor, currency, reason, changed_by, changed_at
                FROM salary_change WHERE employee_id = ? ORDER BY version
                """, (row, index) -> {
            long previous = row.getLong("previous_salary_minor");
            Long previousSalary = row.wasNull() ? null : previous;
            return new History(row.getInt("version"), previousSalary, row.getLong("new_salary_minor"),
                    row.getString("currency"), row.getString("reason"), row.getString("changed_by"),
                    row.getString("changed_at"));
        }, employeeId);
    }

    private static History opening(Map<String, Object> employee) {
        return new History(1, null, OPENING_PAY, "INR", "Starting salary", HR_ONE, (String) employee.get("createdAt"));
    }

    private static String employeeId(Map<String, Object> employee) {
        return (String) employee.get("id");
    }

    private static List<String> itemIds(Map<String, Object> directory) {
        return ((List<?>) directory.get("items")).stream().map(item -> (String) ((Map<?, ?>) item).get("id")).toList();
    }

    private static String payload(String amount, String reason, int version) {
        return """
                {"annualAmount":"%s","reason":"%s","expectedVersion":%d}
                """.formatted(amount, reason, version);
    }

    private static Map<String, Object> success(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return body(response);
    }

    private static Map<String, Object> body(HttpResponse<String> response) {
        return JsonParserFactory.getJsonParser().parseMap(response.body());
    }

    private static void assertError(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(body(response)).containsEntry("code", code);
    }

    private record History(
            int version, Long previous, long amount, String currency, String reason, String actor, String changedAt) {}
}
