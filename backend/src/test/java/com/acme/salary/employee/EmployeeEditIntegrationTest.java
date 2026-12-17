package com.acme.salary.employee;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.acme.salary.authentication.application.AccessTokenIssuer;
import com.acme.salary.configuration.security.JwtProperties;
import com.acme.salary.employee.application.EditEmployee;
import com.acme.salary.employee.application.StaleEmployeeVersionException;
import com.acme.salary.employee.persistence.EmployeeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.json.JsonParserFactory;
import org.springframework.boot.test.context.SpringBootTest;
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
class EmployeeEditIntegrationTest {
    @TempDir
    static Path directory;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("ACME_DB_PATH", () -> directory.resolve("employee-edit.db").toString());
    }

    @LocalServerPort
    private int port;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private AccessTokenIssuer tokens;
    @Autowired
    private JwtProperties jwt;
    @Autowired
    private EmployeeRepository employees;
    @Autowired
    private EditEmployee editEmployee;
    @Autowired
    private PlatformTransactionManager transactions;
    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeEach
    void clearTemporaryDatabase() {
        jdbc.update("DELETE FROM salary_change");
        jdbc.update("DELETE FROM employee");
    }

    @Test
    void editsProfileAndDirectoryAndReportMembershipWithoutChangingMoneyOrHistory() throws Exception {
        var original = register();
        String id = (String) original.get("id");
        var historyBefore = history(id);
        var response = send(put(id, token(), """
                {"displayName":"  山田 花子  ","country":"US","department":"OPS","expectedVersion":1,
                 "employeeCode":"SPOOF","currency":"USD","annualAmount":"1.00","version":99,"createdAt":"spoof"}
                """));
        assertThat(response.statusCode()).isEqualTo(200);
        var updated = body(response);
        assertThat(updated).containsEntry("displayName", "山田 花子").containsEntry("country", "US")
                .containsEntry("department", "OPS").containsEntry("version", 2);
        for (String key : List.of("id", "employeeCode", "currency", "annualAmount", "createdAt")) {
            assertThat(updated.get(key)).isEqualTo(original.get(key));
        }
        assertThat(get("/api/v1/employees/" + id)).isEqualTo(updated);
        assertThat(history(id)).isEqualTo(historyBefore);
        assertThat(get("/api/v1/employees?country=US&department=OPS&q=EMP-EDIT"))
                .containsEntry("totalElements", 1);
        assertThat(get("/api/v1/employees?country=IN")).containsEntry("totalElements", 0);
        var report = get("/api/v1/reports/pay-summary?country=US&department=OPS&currency=INR");
        assertThat((List<?>) report.get("groups")).singleElement().satisfies(group ->
                assertThat((Map<?, ?>) group).extracting("employeeCount", "totalAnnualPay")
                        .containsExactly(1, "600000.00"));
    }

    @Test
    void noOpAndStaleRetriesPreserveTheRecordAndSalaryRevisionUsesTheSharedVersion() throws Exception {
        var original = register();
        String id = (String) original.get("id");
        assertThat(body(send(put(id, token(), payload(" Employee ", "IN", "ENG", 1))))).isEqualTo(original);
        assertThat(send(put(id, token(), payload("Edited", "US", "OPS", 1))).statusCode()).isEqualTo(200);
        assertError(send(put(id, token(), payload("Stale", "US", "OPS", 1))), 409, "STALE_VERSION");
        assertError(revise(id, 1), 409, "STALE_VERSION");
        var revision = revise(id, 2);
        assertThat(revision.statusCode()).isEqualTo(200);
        assertThat(body(revision)).containsEntry("version", 3).containsEntry("annualAmount", "720000.00");
        var history = history(id);
        assertThat(((List<?>) history.get("items")).stream()
                .map(item -> ((Number) ((Map<?, ?>) item).get("version")).intValue()).toList())
                .containsExactly(3, 1);
        assertThat(send(put(id, token(), payload("Edited again", "GB", "SALES", 3))).statusCode()).isEqualTo(200);
        assertThat(history(id)).isEqualTo(history);
    }

    @ParameterizedTest
    @CsvSource({
            "'{\"displayName\":\"\",\"country\":\"IN\",\"department\":\"ENG\",\"expectedVersion\":1}', displayName",
            "'{\"displayName\":\"Name\",\"country\":\"ZZ\",\"department\":\"ENG\",\"expectedVersion\":1}', country",
            "'{\"displayName\":\"Name\",\"country\":\"IN\",\"department\":\"eng\",\"expectedVersion\":1}', department",
            "'{\"displayName\":\"Name\",\"country\":\"IN\",\"department\":\"ENG\"}', expectedVersion",
            "'{\"displayName\":\"Name\",\"country\":\"IN\",\"department\":\"ENG\",\"expectedVersion\":0}', expectedVersion",
            "'{\"displayName\":\"Name\",\"country\":\"IN\",\"department\":\"ENG\",\"expectedVersion\":1.0}', expectedVersion",
            "'{\"displayName\":\"Name\",\"country\":\"IN\",\"department\":\"ENG\",\"expectedVersion\":\"1\"}', expectedVersion",
            "'{\"displayName\":\"Name\",\"country\":\"IN\",\"department\":\"ENG\",\"expectedVersion\":2147483648}', expectedVersion"
    })
    void invalidInputsReturnFieldErrorsWithoutChangingData(String json, String field) throws Exception {
        var original = register();
        String id = (String) original.get("id");
        var response = send(put(id, token(), json));
        assertError(response, 400, "VALIDATION");
        assertThat(((Map<?, ?>) body(response).get("fieldErrors")).containsKey(field)).isTrue();
        assertThat(get("/api/v1/employees/" + id)).isEqualTo(original);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM salary_change", Integer.class)).isEqualTo(1);
    }

    @Test
    void handlesAuthorizationMissingEmployeesAndMalformedIds() throws Exception {
        String id = (String) register().get("id");
        String json = payload("Name", "US", "OPS", 1);
        assertError(send(put(id, null, json)), 401, "UNAUTHENTICATED");
        assertError(send(put(id, "invalid-token", json)), 401, "UNAUTHENTICATED");
        assertError(send(put(id, tokens.issue("viewer", Set.of("viewer")).accessToken(), json)), 403, "FORBIDDEN");
        assertError(send(put(UUID.randomUUID().toString(), token(), json)), 404, "EMPLOYEE_NOT_FOUND");
        assertError(send(put("1-1-1-1-1", token(), json)), 400, "VALIDATION");
    }

    @Test
    void databaseFailureRollsBackProfileVersionTimestampAndPay() throws Exception {
        var original = register();
        String id = (String) original.get("id");
        jdbc.execute("""
                CREATE TRIGGER fail_profile BEFORE UPDATE ON employee
                WHEN NEW.display_name = 'Forced failure'
                BEGIN SELECT RAISE(ABORT, 'private profile failure'); END
                """);
        try {
            var response = send(put(id, token(), payload("Forced failure", "US", "OPS", 1)));
            assertError(response, 500, "INTERNAL_ERROR");
            assertThat(response.body()).doesNotContain("private profile failure", "SQLITE", "UPDATE");
            assertThat(get("/api/v1/employees/" + id)).isEqualTo(original);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM salary_change", Integer.class)).isEqualTo(1);
        } finally {
            jdbc.execute("DROP TRIGGER fail_profile");
        }
    }

    @Test
    void hibernateRejectsAStaleManagedProfileAtFlush() throws Exception {
        var original = register();
        UUID id = UUID.fromString((String) original.get("id"));
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            employees.findById(id).orElseThrow();
            jdbc.update("UPDATE employee SET version = version + 1 WHERE id = ?", id.toString());
            assertThatThrownBy(() -> editEmployee.edit(new EditEmployee.Command(id, "Name", "US", "OPS", 1)))
                    .isInstanceOf(StaleEmployeeVersionException.class);
            status.setRollbackOnly();
        });
        assertThat(get("/api/v1/employees/" + id)).isEqualTo(original);
    }

    @RepeatedTest(3)
    void concurrentProfileEditsHaveExactlyOneWinner() throws Exception {
        String id = (String) register().get("id");
        race(put(id, token(), payload("First", "US", "OPS", 1)),
                put(id, token(), payload("Second", "GB", "SALES", 1)));
        assertThat(get("/api/v1/employees/" + id)).containsEntry("version", 2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM salary_change", Integer.class)).isEqualTo(1);
    }

    @RepeatedTest(3)
    void profileAndSalaryRevisionCannotOverwriteEachOther() throws Exception {
        String id = (String) register().get("id");
        var salaryRequest = request("/api/v1/employees/" + id + "/salary-revisions", token())
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString("""
                        {"annualAmount":"720000.00","reason":"Concurrent salary review","expectedVersion":1}
                        """)).build();
        race(put(id, token(), payload("Profile winner", "US", "OPS", 1)), salaryRequest);
        var current = get("/api/v1/employees/" + id);
        assertThat(current).containsEntry("version", 2);
        boolean profileWon = current.get("displayName").equals("Profile winner");
        assertThat(current.get("annualAmount")).isEqualTo(profileWon ? "600000.00" : "720000.00");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM salary_change", Integer.class)).isEqualTo(profileWon ? 1 : 2);
    }

    private void race(HttpRequest first, HttpRequest second) throws Exception {
        var start = new CyclicBarrier(2);
        try (var callers = Executors.newFixedThreadPool(2)) {
            var a = callers.submit(() -> { start.await(5, TimeUnit.SECONDS); return send(first); });
            var b = callers.submit(() -> { start.await(5, TimeUnit.SECONDS); return send(second); });
            var left = a.get(20, TimeUnit.SECONDS);
            var right = b.get(20, TimeUnit.SECONDS);
            assertThat(new int[]{left.statusCode(), right.statusCode()}).containsExactlyInAnyOrder(200, 409);
            assertError(left.statusCode() == 409 ? left : right, 409, "STALE_VERSION");
        }
    }

    private Map<String, Object> register() throws Exception {
        var response = send(request("/api/v1/employees", token()).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("""
                        {"employeeCode":"EMP-EDIT","displayName":"Employee","country":"IN","department":"ENG",
                         "currency":"INR","annualAmount":"600000.00"}
                        """)).build());
        assertThat(response.statusCode()).isEqualTo(201);
        return body(response);
    }

    private HttpResponse<String> revise(String id, int version) throws Exception {
        return send(request("/api/v1/employees/" + id + "/salary-revisions", token())
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString("""
                        {"annualAmount":"720000.00","reason":"After profile edit","expectedVersion":%d}
                        """.formatted(version))).build());
    }

    private HttpRequest put(String id, String token, String json) {
        return request("/api/v1/employees/" + id + "/profile", token).header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(json)).build();
    }

    private HttpRequest.Builder request(String path, String token) {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
        return token == null ? request : request.header("Authorization", "Bearer " + token);
    }

    private Map<String, Object> get(String path) throws Exception {
        var response = send(request(path, token()).GET().build());
        assertThat(response.statusCode()).isEqualTo(200);
        return body(response);
    }

    private Map<String, Object> history(String id) throws Exception {
        return get("/api/v1/employees/" + id + "/salary-history");
    }

    private HttpResponse<String> send(HttpRequest request) throws Exception {
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private String token() {
        return tokens.issue("hr1", Set.of(jwt.requiredScope())).accessToken();
    }

    private static String payload(String name, String country, String department, int version) {
        return """
                {"displayName":"%s","country":"%s","department":"%s","expectedVersion":%d}
                """.formatted(name, country, department, version);
    }

    private static Map<String, Object> body(HttpResponse<String> response) {
        return JsonParserFactory.getJsonParser().parseMap(response.body());
    }

    private static void assertError(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(body(response)).containsEntry("code", code);
    }
}
