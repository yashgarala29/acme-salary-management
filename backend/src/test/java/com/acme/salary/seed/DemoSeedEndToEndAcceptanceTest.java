package com.acme.salary.seed;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.acme.salary.authentication.application.AccessTokenIssuer;
import com.acme.salary.configuration.security.JwtProperties;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.json.JsonParserFactory;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext
class DemoSeedEndToEndAcceptanceTest {

    @TempDir
    static Path databaseDirectory;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("ACME_DB_PATH", () -> databaseDirectory.resolve("seed-e2e-demo.db").toString());
    }

    @LocalServerPort
    private int port;

    @Autowired
    private AccessTokenIssuer tokens;

    @Autowired
    private JwtProperties jwtProperties;

    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeAll
    static void seedTenThousandEmployees(@Autowired DemoEmployeeSeeder seeder) {
        DemoSeedResult result = seeder.seed();
        assertThat(result.insertedEmployees()).isEqualTo(10_000);
    }

    @Test
    void allThreeSeededAccountsCanSignInAndSeeTheSharedDirectory() throws Exception {
        for (String username : List.of("hr1", "hr2", "hr3")) {
            var login = send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/auth/login"))
                    .timeout(Duration.ofSeconds(10)).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("""
                            {"username":"%s","password":"Abc@123"}
                            """.formatted(username))).build());
            assertThat(login.statusCode()).isEqualTo(200);
            String token = (String) body(login).get("accessToken");
            assertThat(get("/api/v1/employees?size=1", token)).containsEntry("totalElements", 10_000);
        }
    }

    @Test
    void directoryTraversesAllTenThousandEmployeesWithoutDuplicatesOrMissingRecords() throws Exception {
        String token = hrToken();
        var firstPage = get("/api/v1/employees", token);
        assertThat(firstPage)
                .containsEntry("page", 0)
                .containsEntry("size", 25)
                .containsEntry("totalElements", 10_000)
                .containsEntry("totalPages", 400)
                .containsEntry("hasNext", true)
                .containsEntry("hasPrevious", false);
        assertThat(items(firstPage).get(0)).containsEntry("employeeCode", "DEMO-00001");

        var lastPage = get("/api/v1/employees?page=399&size=25", token);
        assertThat(lastPage)
                .containsEntry("page", 399)
                .containsEntry("hasNext", false)
                .containsEntry("hasPrevious", true);
        assertThat(items(lastPage)).hasSize(25);
        assertThat(items(lastPage).get(24)).containsEntry("employeeCode", "DEMO-10000");

        var seenIds = new HashSet<String>(10_000);
        for (int page = 0; page < 100; page++) {
            var batchPage = get("/api/v1/employees?page=" + page + "&size=100", token);
            for (Map<String, Object> item : items(batchPage)) {
                assertThat(seenIds.add((String) item.get("id"))).isTrue();
            }
        }
        assertThat(seenIds).hasSize(10_000);
    }

    @Test
    void directoryFiltersMatchExactSeededCountryAndDepartmentTotals() throws Exception {
        String token = hrToken();
        assertThat(get("/api/v1/employees?country=IN&size=1", token)).containsEntry("totalElements", 5_000);
        assertThat(get("/api/v1/employees?country=US&size=1", token)).containsEntry("totalElements", 3_000);
        assertThat(get("/api/v1/employees?country=GB&size=1", token)).containsEntry("totalElements", 2_000);

        assertThat(get("/api/v1/employees?department=ENG&size=1", token)).containsEntry("totalElements", 5_000);
        assertThat(get("/api/v1/employees?department=OPS&size=1", token)).containsEntry("totalElements", 3_000);
        assertThat(get("/api/v1/employees?department=SALES&size=1", token)).containsEntry("totalElements", 2_000);
    }

    @Test
    void catalogApiCoversEverySeededCountryCurrencyAndDepartment() throws Exception {
        String token = hrToken();
        var catalogs = get("/api/v1/catalogs", token);
        assertThat(codes(catalogs, "countries")).containsExactly("GB", "IN", "US");
        assertThat(codes(catalogs, "currencies")).containsExactly("GBP", "INR", "USD");
        assertThat(codes(catalogs, "departments")).containsExactly("ENG", "OPS", "SALES");
    }

    @Test
    void reportingAndRevisionWorkflowsReflectExactSeededTotalsAndDeltas(@Autowired DemoEmployeeGenerator generator)
            throws Exception {
        String token = hrToken();
        var expectedByCurrency = expectedCurrencyTotals(generator.generateAll());

        var reportBefore = get("/api/v1/reports/pay-summary", token);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> groupsBefore = (List<Map<String, Object>>) reportBefore.get("groups");
        assertThat(groupsBefore).hasSize(3);

        for (Map<String, Object> group : groupsBefore) {
            String currency = (String) group.get("currency");
            CurrencyExpectation expected = expectedByCurrency.get(currency);
            assertThat(group)
                    .containsEntry("employeeCount", expected.count())
                    .containsEntry("totalAnnualPay", expected.total())
                    .containsEntry("averageAnnualPay", expected.average())
                    .containsEntry("minAnnualPay", expected.min())
                    .containsEntry("maxAnnualPay", expected.max());
        }

        UUID targetId = DemoEmployeeGenerator.deterministicUuid("DEMO-00050");
        var detailBefore = get("/api/v1/employees/" + targetId, token);
        BigDecimal beforeAmount = new BigDecimal((String) detailBefore.get("annualAmount"));
        BigDecimal delta = new BigDecimal("50000.25");
        BigDecimal newAmount = beforeAmount.add(delta);

        var revisedResponse = send(request("/api/v1/employees/" + targetId + "/salary-revisions", token)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("""
                        {"annualAmount":"%s","reason":"Seed acceptance revision","expectedVersion":1}
                        """.formatted(newAmount.toPlainString())))
                .build());
        assertThat(revisedResponse.statusCode()).isEqualTo(200);
        assertThat(body(revisedResponse))
                .containsEntry("version", 2)
                .containsEntry("annualAmount", newAmount.toPlainString());

        var history = get("/api/v1/employees/" + targetId + "/salary-history", token);
        assertThat(history).containsEntry("totalElements", 2);
        assertThat(items(history)).extracting(item -> (Integer) item.get("version")).containsExactly(2, 1);

        var reportAfter = get("/api/v1/reports/pay-summary?currency=INR", token);
        @SuppressWarnings("unchecked")
        Map<String, Object> inrAfter = ((List<Map<String, Object>>) reportAfter.get("groups")).get(0);
        BigDecimal expectedInrTotalAfter = new BigDecimal(expectedByCurrency.get("INR").total()).add(delta);
        assertThat(inrAfter)
                .containsEntry("employeeCount", 5_000)
                .containsEntry("totalAnnualPay", expectedInrTotalAfter.toPlainString());
    }

    private static Map<String, CurrencyExpectation> expectedCurrencyTotals(List<com.acme.salary.employee.domain.Employee> employees) {
        var totals = new HashMap<String, BigInteger>();
        var counts = new HashMap<String, Integer>();
        var mins = new HashMap<String, Long>();
        var maxes = new HashMap<String, Long>();
        for (var employee : employees) {
            String currency = employee.salary().currency();
            long minor = employee.salary().minorUnits();
            totals.merge(currency, BigInteger.valueOf(minor), BigInteger::add);
            counts.merge(currency, 1, Integer::sum);
            mins.merge(currency, minor, Math::min);
            maxes.merge(currency, minor, Math::max);
        }
        var expected = new HashMap<String, CurrencyExpectation>();
        for (String currency : counts.keySet()) {
            int count = counts.get(currency);
            BigDecimal total = new BigDecimal(totals.get(currency), 2);
            BigDecimal avg = total.divide(BigDecimal.valueOf(count), 2, RoundingMode.HALF_UP);
            expected.put(currency, new CurrencyExpectation(
                    count,
                    total.toPlainString(),
                    avg.toPlainString(),
                    BigDecimal.valueOf(mins.get(currency), 2).toPlainString(),
                    BigDecimal.valueOf(maxes.get(currency), 2).toPlainString()));
        }
        return expected;
    }

    private String hrToken() {
        return tokens.issue("hr1", Set.of(jwtProperties.requiredScope())).accessToken();
    }

    private Map<String, Object> get(String path, String token) throws Exception {
        var response = send(request(path, token).GET().build());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return body(response);
    }

    private HttpRequest.Builder request(String path, String token) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(10))
                .header("Authorization", "Bearer " + token);
    }

    private HttpResponse<String> send(HttpRequest request) throws Exception {
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static Map<String, Object> body(HttpResponse<String> response) {
        return JsonParserFactory.getJsonParser().parseMap(response.body());
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> items(Map<String, Object> page) {
        return (List<Map<String, Object>>) page.get("items");
    }

    @SuppressWarnings("unchecked")
    private static List<String> codes(Map<String, Object> catalogs, String key) {
        return ((List<Map<String, Object>>) catalogs.get(key)).stream()
                .map(entry -> (String) entry.get("code"))
                .toList();
    }

    private record CurrencyExpectation(int count, String total, String average, String min, String max) {}
}
