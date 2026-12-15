package com.acme.salary.employee;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.acme.salary.authentication.application.AccessTokenIssuer;
import com.acme.salary.configuration.security.JwtProperties;
import org.junit.jupiter.api.BeforeAll;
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

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext
class EmployeeDirectoryIntegrationTest {

    private static final String PATH = "/api/v1/employees";
    private static final String UTC = "2026-01-01T00:00:00Z";
    private static final String UTC_FRACTION = "2026-01-01T00:00:00.100Z";
    private final HttpClient http = HttpClient.newHttpClient();

    @TempDir
    static Path databaseDirectory;

    @DynamicPropertySource
    static void configureDatabase(DynamicPropertyRegistry registry) {
        registry.add("ACME_DB_PATH", () -> databaseDirectory.resolve("directory-test.db").toString());
    }

    @LocalServerPort
    private int port;

    @Autowired
    private AccessTokenIssuer tokens;

    @Autowired
    private JwtProperties jwtProperties;

    @BeforeAll
    static void insertFixtures(@Autowired JdbcTemplate jdbc) {
        insert(jdbc, 1, "Yash Garala", "IN", "ENG", "INR", 120_000_000, UTC, "2026-01-01T00:00:00.500Z");
        insert(jdbc, 2, "Yash Garala", "IN", "ENG", "INR", 50_000_000, UTC_FRACTION, UTC_FRACTION);
        insert(jdbc, 3, "Yashika Mehta", "IN", "OPS", "INR", 100_000_000, UTC, UTC);
        insert(jdbc, 4, "Sam 100% Ready", "US", "ENG", "USD", 120_000_000, UTC, UTC);
        insert(jdbc, 5, "Sam_Example", "GB", "SALES", "GBP", 50_000_000, UTC, UTC);
        insert(jdbc, 6, "A!lias", "IN", "ENG", "INR", 120_000_000, UTC, UTC);
        insert(jdbc, 7, "山田 花子", "US", "OPS", "INR", 150_000_000, UTC, UTC);
        insert(jdbc, 8, "Élodie", "GB", "OPS", "GBP", 125_075, UTC, UTC);
        for (int number = 9; number <= 32; number++) {
            insert(jdbc, number, "Directory fixture", "GB", "SALES", "GBP", 120_000_000, UTC, UTC);
        }
    }

    @Test
    void defaultsToEmployeeCodeAscendingAndReturnsPageMetadataAndExactSalaryStrings() throws Exception {
        var page = get("");
        assertThat(page).containsEntry("page", 0).containsEntry("size", 25).containsEntry("totalElements", 32)
                .containsEntry("totalPages", 2).containsEntry("hasNext", true).containsEntry("hasPrevious", false);
        assertThat(codes(page)).hasSize(25).startsWith(code(1), code(2)).endsWith(code(25));
        assertThat(items(page).get(0).get("annualAmount")).isEqualTo("1200000.00");
    }

    @Test
    void searchesNamesAndCodesUsingAsciiCaseFoldingAndLiteralWildcards() throws Exception {
        assertThat(codes(get("?q=emp-00002"))).containsExactly(code(2));
        assertThat(codes(get("?q=%20gArAlA%20"))).containsExactly(code(1), code(2));
        assertThat(codes(get("?q=%25"))).containsExactly(code(4));
        assertThat(codes(get("?q=_"))).containsExactly(code(5));
        assertThat(codes(get("?q=%21"))).containsExactly(code(6));
        assertThat(codes(get("?q=%E5%B1%B1%E7%94%B0"))).containsExactly(code(7));
        assertThat(codes(get("?q=%C3%A9lodie"))).isEmpty();
        assertThat(codes(get("?q=%20%20"))).hasSize(25);
    }

    @Test
    void combinesCountryDepartmentAndSearchAndCountsUsingTheSameFilters() throws Exception {
        assertThat(codes(get("?country=IN"))).containsExactly(code(1), code(2), code(3), code(6));
        assertThat(codes(get("?department=ENG"))).containsExactly(code(1), code(2), code(4), code(6));
        var filtered = get("?country=IN&department=ENG&q=yash&size=1&page=1");
        assertThat(codes(filtered)).containsExactly(code(2));
        assertThat(filtered).containsEntry("totalElements", 2).containsEntry("totalPages", 2)
                .containsEntry("hasNext", false).containsEntry("hasPrevious", true);
    }

    @Test
    void appliesInclusiveSalaryBoundsAndKeepsCurrenciesSeparate() throws Exception {
        assertThat(codes(get("?currency=INR&minSalary=500000&maxSalary=1200000")))
                .containsExactly(code(1), code(2), code(3), code(6));
        assertThat(codes(get("?currency=INR&minSalary=1200000"))).containsExactly(code(1), code(6), code(7));
        assertThat(codes(get("?currency=INR&maxSalary=500000"))).containsExactly(code(2));
        assertThat(codes(get("?currency=USD&minSalary=1200000&maxSalary=1200000"))).containsExactly(code(4));
        var precise = get("?currency=GBP&minSalary=1250.75&maxSalary=1250.75");
        assertThat(codes(precise)).containsExactly(code(8));
        assertThat(precise).containsEntry("totalElements", 1);
        assertThat(items(precise).get(0).get("annualAmount")).isEqualTo("1250.75");
    }

    @Test
    void sortsBySalaryInBothDirectionsAndTraversesTiesWithoutLosingRows() throws Exception {
        assertThat(codes(get("?currency=INR&sort=annualAmount&direction=ASC")))
                .containsExactly(code(2), code(3), code(1), code(6), code(7));
        String descending = "?currency=INR&sort=annualAmount&direction=DESC";
        assertThat(codes(get(descending))).containsExactly(code(7), code(6), code(1), code(3), code(2));
        assertThat(codes(get(descending + "&size=2&page=0"))).containsExactly(code(7), code(6));
        assertThat(codes(get(descending + "&size=2&page=1"))).containsExactly(code(1), code(3));
        assertThat(codes(get(descending + "&size=2&page=2"))).containsExactly(code(2));
    }

    @Test
    void sortsNamesCountriesDepartmentsAndTimestampsWithStableTies() throws Exception {
        assertThat(codes(get("?q=yash&sort=displayName&direction=DESC")))
                .containsExactly(code(3), code(2), code(1));
        assertThat(codes(get("?currency=INR&sort=country&direction=DESC")))
                .containsExactly(code(7), code(6), code(3), code(2), code(1));
        assertThat(codes(get("?currency=INR&sort=department&direction=DESC")))
                .containsExactly(code(7), code(3), code(6), code(2), code(1));
        assertThat(codes(get("?q=garala&sort=createdAt"))).containsExactly(code(1), code(2));
        assertThat(codes(get("?q=garala&sort=updatedAt"))).containsExactly(code(2), code(1));
    }

    @Test
    void traversesTheEntireUnchangedDirectoryAndHandlesEmptyAndOutOfRangePages() throws Exception {
        var seen = new ArrayList<String>();
        for (int page = 0; page < 5; page++) {
            seen.addAll(codes(get("?size=7&page=" + page)));
        }
        assertThat(seen).hasSize(32).doesNotHaveDuplicates();
        for (int row = 0; row < seen.size(); row++) {
            assertThat(seen.get(row)).isEqualTo(code(row + 1));
        }

        var empty = get("?q=missing");
        assertThat(codes(empty)).isEmpty();
        assertThat(empty).containsEntry("totalElements", 0).containsEntry("totalPages", 0)
                .containsEntry("hasNext", false).containsEntry("hasPrevious", false);
        var distant = get("?page=2147483647&size=100");
        assertThat(codes(distant)).isEmpty();
        assertThat(distant).containsEntry("page", Integer.MAX_VALUE).containsEntry("totalElements", 32)
                .containsEntry("totalPages", 1).containsEntry("hasNext", false).containsEntry("hasPrevious", true);
    }

    @ParameterizedTest
    @CsvSource({
            "page=-1, page",
            "page=garbage, page",
            "size=0, size",
            "size=101, size",
            "size=, size",
            "country=ZZ, country",
            "department=UNKNOWN, department",
            "department=eng, department",
            "department=%20ENG%20, department",
            "currency=EUR, currency",
            "minSalary=500000, currency",
            "currency=INR&minSalary=1000000&maxSalary=500000, maxSalary",
            "currency=INR&maxSalary=1e6, maxSalary",
            "sort=annualAmount, sort",
            "sort=employee_code, sort",
            "sort=employeeCode%3BDROP%20TABLE%20employee, sort",
            "direction=SIDEWAYS, direction"
    })
    void rejectsInvalidParametersWithFieldSpecificErrors(String query, String field) throws Exception {
        var response = send("?" + query, hrToken());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(400);
        var body = body(response);
        assertThat(body).containsEntry("code", "VALIDATION");
        assertThat(((Map<?, ?>) body.get("fieldErrors")).get(field)).isInstanceOf(String.class);
    }

    @Test
    void enforcesHrAuthorizationForTheDirectory() throws Exception {
        assertThat(send("", null).statusCode()).isEqualTo(401);
        assertThat(send("", "invalid-token").statusCode()).isEqualTo(401);
        assertThat(send("", tokens.issue("viewer", Set.of("viewer")).accessToken()).statusCode()).isEqualTo(403);
    }

    private static void insert(JdbcTemplate jdbc, int number, String name, String country, String department,
                               String currency, long amount, String createdAt, String updatedAt) {
        jdbc.update("""
                INSERT INTO employee (id, employee_code, display_name, country_code, department_code,
                    currency, annual_salary_minor, version, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, 1, ?, ?)
                """, "00000000-0000-0000-0000-%012d".formatted(number), code(number), name, country, department,
                currency, amount, createdAt, updatedAt);
    }

    private static String code(int number) {
        return String.format(Locale.ROOT, "EMP-%05d", number);
    }

    private String hrToken() {
        return tokens.issue("hr1", Set.of(jwtProperties.requiredScope())).accessToken();
    }

    private Map<String, Object> get(String query) throws Exception {
        var response = send(query, hrToken());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return body(response);
    }

    private HttpResponse<String> send(String query, String token) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + PATH + query))
                .timeout(Duration.ofSeconds(10)).GET();
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static Map<String, Object> body(HttpResponse<String> response) {
        return JsonParserFactory.getJsonParser().parseMap(response.body());
    }

    private static List<Map<?, ?>> items(Map<String, Object> response) {
        var items = new ArrayList<Map<?, ?>>();
        for (Object item : (List<?>) response.get("items")) {
            items.add((Map<?, ?>) item);
        }
        return items;
    }

    private static List<String> codes(Map<String, Object> page) {
        return items(page).stream().map(item -> (String) item.get("employeeCode")).toList();
    }
}
