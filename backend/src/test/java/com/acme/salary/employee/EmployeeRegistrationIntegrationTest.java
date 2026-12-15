package com.acme.salary.employee;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import com.acme.salary.authentication.application.AccessTokenIssuer;
import com.acme.salary.configuration.security.JwtProperties;
import com.acme.salary.employee.persistence.DepartmentRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.json.JsonParserFactory;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("demo")
@DirtiesContext
class EmployeeRegistrationIntegrationTest {

    private static final String EMPLOYEES = "/api/v1/employees";

    @TempDir
    static Path databaseDirectory;

    @DynamicPropertySource
    static void configureDatabase(DynamicPropertyRegistry registry) {
        registry.add("ACME_DB_PATH", () -> databaseDirectory.resolve("employee-test.db").toString());
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DepartmentRepository departments;

    @Autowired
    private AccessTokenIssuer tokens;

    @Autowired
    private JwtProperties jwtProperties;

    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void appliesEmployeeMigrationsAndSeedsTheDepartmentCatalog() {
        assertThat(jdbc.queryForList("SELECT version FROM flyway_schema_history WHERE version IS NOT NULL",
                String.class)).containsExactlyInAnyOrder("1", "2", "3");
        assertThat(jdbc.queryForList("SELECT code || ':' || name FROM department ORDER BY code", String.class))
                .containsExactly("ENG:Engineering", "OPS:Operations", "SALES:Sales");
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM pragma_table_list
                WHERE name IN ('department', 'employee', 'salary_change') AND strict = 1
                """, Integer.class)).isEqualTo(3);
    }

    @Test
    void resolvesFlywayDepartmentCodesWithTheJpaRepository() {
        assertThat(departments.existsByCode("ENG")).isTrue();
        assertThat(departments.existsByCode("OPS")).isTrue();
        assertThat(departments.existsByCode("SALES")).isTrue();
        assertThat(departments.existsByCode("UNKNOWN")).isFalse();
        assertThat(departments.existsByCode("eng")).isFalse();
        assertThat(departments.existsByCode(" ENG ")).isFalse();
    }

    @Test
    void registersAndRetrievesExactSalaryAndWritesOneOpeningHistoryEntry() throws Exception {
        String token = loginAsHr2();
        var created = send(registration(token, """
                {"employeeCode":"  emp-precise  ","displayName":"  山田 花子  ","country":"US",
                 "department":"ENG","currency":"INR","annualAmount":"99999999999999.99",
                 "id":"11111111-1111-1111-1111-111111111111","version":50,
                 "createdAt":"2000-01-01T00:00:00Z","updatedAt":"2000-01-01T00:00:00Z","changedBy":"spoofed"}
                """));
        assertThat(created.statusCode()).isEqualTo(201);
        var employee = body(created);
        String id = (String) employee.get("id");
        String path = EMPLOYEES + "/" + id;
        String createdAt = (String) employee.get("createdAt");
        assertThat(UUID.fromString(id).toString()).isEqualTo(id).isNotEqualTo("11111111-1111-1111-1111-111111111111");
        assertThat(Instant.parse(createdAt)).isAfter(Instant.parse("2000-01-01T00:00:00Z"));
        assertThat(created.headers().firstValue("Location")).hasValue(path);
        assertThat(employee).containsEntry("employeeCode", "EMP-PRECISE")
                .containsEntry("displayName", "山田 花子")
                .containsEntry("country", "US")
                .containsEntry("department", "ENG")
                .containsEntry("currency", "INR")
                .containsEntry("annualAmount", "99999999999999.99")
                .containsEntry("version", 1)
                .containsEntry("updatedAt", createdAt);

        var detail = send(request(path, token).GET().build());
        assertThat(detail.statusCode()).isEqualTo(200);
        assertThat(body(detail)).isEqualTo(employee);

        assertThat(jdbc.queryForObject("SELECT annual_salary_minor FROM employee WHERE id = ?", Long.class, id))
                .isEqualTo(9_999_999_999_999_999L);
        var change = jdbc.queryForMap("SELECT * FROM salary_change WHERE employee_id = ?", id);
        assertThat(change).containsEntry("version", 1)
                .containsEntry("previous_salary_minor", null)
                .containsEntry("new_salary_minor", 9_999_999_999_999_999L)
                .containsEntry("currency", "INR")
                .containsEntry("reason", "Starting salary")
                .containsEntry("changed_by", "hr2")
                .containsEntry("changed_at", createdAt);
    }

    @Test
    void reportsMissingAndMalformedEmployeeIdsDifferently() throws Exception {
        String token = hrToken();
        var missing = send(request(EMPLOYEES + "/11111111-1111-1111-1111-111111111111", token).GET().build());
        assertError(missing, 404, "EMPLOYEE_NOT_FOUND");
        for (String id : new String[]{"not-a-uuid", "1-1-1-1-1"}) {
            var malformed = send(request(EMPLOYEES + "/" + id, token).GET().build());
            assertError(malformed, 400, "VALIDATION");
            assertFieldError(malformed, "id");
        }
    }

    @Test
    void rejectsAnonymousUsersAndTokensWithoutHrScopeOnBothEndpoints() throws Exception {
        String path = EMPLOYEES + "/00000000-0000-0000-0000-000000000001";
        assertError(send(request(path, null).GET().build()), 401, "UNAUTHENTICATED");
        assertError(send(registration(null, employee("EMP-ANONYMOUS", "\"1.00\""))), 401, "UNAUTHENTICATED");

        String viewer = tokens.issue("viewer", Set.of("viewer")).accessToken();
        assertError(send(request(path, viewer).GET().build()), 403, "FORBIDDEN");
        assertError(send(registration(viewer, employee("EMP-VIEWER", "\"1.00\""))), 403, "FORBIDDEN");
        assertThat(employeeCount("EMP-ANONYMOUS")).isZero();
        assertThat(employeeCount("EMP-VIEWER")).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"0\"", "\"1.009\"", "\"1e3\"", "10.01", "null"})
    void rejectsInvalidSalaryAndRequiresADecimalString(String amountJson) throws Exception {
        var response = send(registration(hrToken(), employee("EMP-BAD-AMOUNT", amountJson)));

        assertError(response, 400, "VALIDATION");
        assertFieldError(response, "annualAmount");
        assertThat(employeeCount("EMP-BAD-AMOUNT")).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"UNKNOWN", "eng", " ENG "})
    void rejectsUnknownAndNonCanonicalDepartmentCodesWithoutCreatingAnEmployee(String department) throws Exception {
        var response = send(registration(hrToken(), """
                {"employeeCode":"EMP-BAD-DEPT","displayName":"Employee","country":"GB",
                 "department":"%s","currency":"GBP","annualAmount":"100.00"}
                """.formatted(department)));

        assertError(response, 400, "VALIDATION");
        assertThat(body(response)).containsEntry("fieldErrors", Map.of("department", "Choose an existing department"));
        assertThat(employeeCount("EMP-BAD-DEPT")).isZero();
    }

    @Test
    void preservesClientErrorStatusForUnsupportedMediaType() throws Exception {
        var response = send(request(EMPLOYEES, hrToken())
                .header("Content-Type", "text/plain")
                .POST(HttpRequest.BodyPublishers.ofString("not JSON"))
                .build());

        assertError(response, 415, "REQUEST_ERROR");
    }

    @Test
    void returnsConflictForExactAndNormalizedDuplicates() throws Exception {
        String token = hrToken();
        var created = send(registration(token, employee("EMP-DUPLICATE", "\"10\"")));
        assertThat(created.statusCode()).isEqualTo(201);
        assertThat(body(created)).containsEntry("annualAmount", "10.00");

        for (String code : new String[]{"EMP-DUPLICATE", " emp-duplicate "}) {
            var duplicate = send(registration(token, employee(code, "\"25.00\"")));
            assertError(duplicate, 409, "DUPLICATE_EMPLOYEE_CODE");
            assertFieldError(duplicate, "employeeCode");
        }
        assertThat(employeeCount("EMP-DUPLICATE")).isEqualTo(1);
        assertThat(historyCount("EMP-DUPLICATE")).isEqualTo(1);
    }

    @Test
    void rollsBackEmployeeInsertWhenTheRealHistoryInsertFails() throws Exception {
        jdbc.execute("""
                CREATE TRIGGER fail_opening_salary BEFORE INSERT ON salary_change
                WHEN (SELECT employee_code FROM employee WHERE id = NEW.employee_id) = 'EMP-ROLLBACK'
                BEGIN
                    SELECT RAISE(ABORT, 'forced history failure');
                END
                """);
        try {
            var response = send(registration(hrToken(), employee("EMP-ROLLBACK", "\"10.00\"")));
            assertError(response, 500, "INTERNAL_ERROR");
            assertThat(response.body()).doesNotContain("forced history failure", "salary_change", "SQLITE");
            assertThat(employeeCount("EMP-ROLLBACK")).isZero();
            assertThat(historyCount("EMP-ROLLBACK")).isZero();
        } finally {
            jdbc.execute("DROP TRIGGER fail_opening_salary");
        }
    }

    @Test
    void concurrentNormalizedDuplicatesProduceOneEmployeeAndOneHistoryEntry() throws Exception {
        String token = hrToken();
        var first = http.sendAsync(registration(token, employee("EMP-RACE", "\"10.00\"")),
                HttpResponse.BodyHandlers.ofString());
        var second = http.sendAsync(registration(token, employee(" emp-race ", "\"20.00\"")),
                HttpResponse.BodyHandlers.ofString());

        var firstResponse = first.get(15, TimeUnit.SECONDS);
        var secondResponse = second.get(15, TimeUnit.SECONDS);
        assertThat(new int[]{firstResponse.statusCode(), secondResponse.statusCode()})
                .containsExactlyInAnyOrder(201, 409);
        var conflict = firstResponse.statusCode() == 409 ? firstResponse : secondResponse;
        assertError(conflict, 409, "DUPLICATE_EMPLOYEE_CODE");
        assertThat(employeeCount("EMP-RACE")).isEqualTo(1);
        assertThat(historyCount("EMP-RACE")).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT e.annual_salary_minor = h.new_salary_minor
                FROM employee e JOIN salary_change h ON h.employee_id = e.id WHERE e.employee_code = ?
                """, Integer.class, "EMP-RACE")).isEqualTo(1);
    }

    private String loginAsHr2() throws Exception {
        var login = send(request("/api/v1/auth/login", null)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("""
                        {"username":"hr2","password":"Abc@123"}
                        """)).build());
        assertThat(login.statusCode()).isEqualTo(200);
        return (String) body(login).get("accessToken");
    }

    private String hrToken() {
        return tokens.issue("hr1", Set.of(jwtProperties.requiredScope())).accessToken();
    }

    private static String employee(String code, String amountJson) {
        return """
                {"employeeCode":"%s","displayName":"Employee","country":"GB",
                 "department":"OPS","currency":"GBP","annualAmount":%s}
                """.formatted(code, amountJson);
    }

    private HttpRequest registration(String token, String payload) {
        return request(EMPLOYEES, token).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload)).build();
    }

    private HttpRequest.Builder request(String path, String token) {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(10));
        return token == null ? request : request.header("Authorization", "Bearer " + token);
    }

    private HttpResponse<String> send(HttpRequest request) throws Exception {
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private int employeeCount(String code) {
        return jdbc.queryForObject("SELECT count(*) FROM employee WHERE employee_code = ?", Integer.class, code);
    }

    private int historyCount(String code) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM salary_change h JOIN employee e ON h.employee_id = e.id
                WHERE e.employee_code = ?
                """, Integer.class, code);
    }

    private static Map<String, Object> body(HttpResponse<String> response) {
        return JsonParserFactory.getJsonParser().parseMap(response.body());
    }

    private static void assertError(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(body(response)).containsEntry("code", code);
    }

    private static void assertFieldError(HttpResponse<String> response, String field) {
        assertThat(((Map<?, ?>) body(response).get("fieldErrors")).get(field)).isInstanceOf(String.class);
    }
}
