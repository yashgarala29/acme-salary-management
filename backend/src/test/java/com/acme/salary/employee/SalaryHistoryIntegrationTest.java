package com.acme.salary.employee;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

import com.acme.salary.configuration.security.JwtProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.json.JsonParserFactory;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(SalaryHistoryIntegrationTest.HistoryClock.class)
@DirtiesContext
class SalaryHistoryIntegrationTest {

    private static final String EMPLOYEES = "/api/v1/employees";
    private static final String HR_ONE = "hr1";
    private static final String HR_TWO = "hr2";
    private static final Instant RECORDED_AT = Instant.parse("2026-01-01T00:00:00Z");

    @TempDir
    static Path databaseDirectory;

    @DynamicPropertySource
    static void configureDatabase(DynamicPropertyRegistry registry) {
        registry.add("ACME_DB_PATH", () -> databaseDirectory.resolve("salary-history.db").toString());
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JwtEncoder jwtEncoder;

    @Autowired
    private JwtProperties jwtProperties;

    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void returnsOpeningSalaryWithExplicitNullPreviousAmountAndChanges() throws Exception {
        String token = hrToken(HR_ONE);
        var created = register("HIST-OPEN", "600000.00", "INR", token);
        var page = getHistory(id(created), "", token);

        assertThat(page).containsEntry("page", 0).containsEntry("size", 25).containsEntry("totalElements", 1)
                .containsEntry("totalPages", 1).containsEntry("hasNext", false).containsEntry("hasPrevious", false);
        assertThat(items(page)).containsExactly(opening("600000.00", "INR", HR_ONE));
        assertThat(items(page).get(0).get("changedAt")).isEqualTo(created.get("createdAt"));
    }

    @Test
    void returnsSignedChangesNewestVersionFirstEvenWhenTimestampsAreIdentical() throws Exception {
        String hrOne = hrToken(HR_ONE);
        String hrTwo = hrToken(HR_TWO);
        String employeeId = id(register("HIST-CHAIN", "600000", "INR", hrOne));
        assertThat(revise(employeeId, "720000", "Annual performance review", 1, hrTwo).statusCode()).isEqualTo(200);
        assertThat(revise(employeeId, "900000", "Promotion", 2, hrOne).statusCode()).isEqualTo(200);
        assertThat(revise(employeeId, "850000", "Salary correction", 3, hrTwo).statusCode()).isEqualTo(200);

        assertThat(items(getHistory(employeeId, "", hrOne))).containsExactly(
                change(4, "900000.00", "850000.00", "INR", "-50000.00", "-5.56", "DECREASE", "Salary correction", HR_TWO),
                change(3, "720000.00", "900000.00", "INR", "180000.00", "25.00", "INCREASE", "Promotion", HR_ONE),
                change(2, "600000.00", "720000.00", "INR", "120000.00", "20.00", "INCREASE",
                        "Annual performance review", HR_TWO),
                opening("600000.00", "INR", HR_ONE));
    }

    @Test
    void isolatesHistoryAndCountsByEmployee() throws Exception {
        String hrOne = hrToken(HR_ONE);
        String hrTwo = hrToken(HR_TWO);
        String first = id(register("HIST-ISOLATED-A", "600000", "INR", hrOne));
        String second = id(register("HIST-ISOLATED-B", "80000", "GBP", hrTwo));
        assertThat(revise(first, "720000", "First review", 1, hrTwo).statusCode()).isEqualTo(200);
        assertThat(revise(second, "72000", "Second review", 1, hrOne).statusCode()).isEqualTo(200);

        var firstPage = getHistory(first, "", hrOne);
        var secondPage = getHistory(second, "", hrOne);
        assertThat(firstPage).containsEntry("totalElements", 2);
        assertThat(secondPage).containsEntry("totalElements", 2);
        assertThat(items(firstPage)).containsExactly(
                change(2, "600000.00", "720000.00", "INR", "120000.00", "20.00", "INCREASE", "First review", HR_TWO),
                opening("600000.00", "INR", HR_ONE));
        assertThat(items(secondPage)).containsExactly(
                change(2, "80000.00", "72000.00", "GBP", "-8000.00", "-10.00", "DECREASE", "Second review", HR_ONE),
                opening("80000.00", "GBP", HR_TWO));
    }

    @Test
    void pagesThirtyRecordsWithStableVersionOrderAndAccurateMetadata() throws Exception {
        String token = hrToken(HR_ONE);
        String employeeId = id(register("HIST-PAGED", "600000", "INR", token));
        for (int version = 2; version <= 30; version++) {
            var revised = revise(employeeId, Integer.toString(600000 + version), "Review " + version, version - 1, token);
            assertThat(revised.statusCode()).as(revised.body()).isEqualTo(200);
        }

        var seen = new ArrayList<Integer>();
        for (int pageNumber = 0; pageNumber < 4; pageNumber++) {
            var page = getHistory(employeeId, "?page=" + pageNumber + "&size=10", token);
            assertThat(page).containsEntry("page", pageNumber).containsEntry("size", 10)
                    .containsEntry("totalElements", 30).containsEntry("totalPages", 3)
                    .containsEntry("hasNext", pageNumber < 2).containsEntry("hasPrevious", pageNumber > 0);
            var versions = items(page).stream().map(item -> (Integer) item.get("version")).toList();
            int top = 30 - pageNumber * 10;
            assertThat(versions).containsExactlyElementsOf(IntStream.range(0, pageNumber == 3 ? 0 : 10)
                    .mapToObj(offset -> top - offset).toList());
            seen.addAll(versions);
        }
        assertThat(seen).hasSize(30).doesNotHaveDuplicates()
                .containsExactlyElementsOf(IntStream.range(0, 30).mapToObj(index -> 30 - index).toList());
        var beyond = getHistory(employeeId, "?page=2147483647&size=100", token);
        assertThat(items(beyond)).isEmpty();
        assertThat(beyond).containsEntry("totalElements", 30).containsEntry("totalPages", 1)
                .containsEntry("hasNext", false).containsEntry("hasPrevious", true);
    }

    @Test
    void failedRevisionsLeaveHistoryUnchanged() throws Exception {
        String token = hrToken(HR_ONE);
        String employeeId = id(register("HIST-FAILED", "600000", "INR", token));
        assertThat(revise(employeeId, "720000", "Accepted revision", 1, token).statusCode()).isEqualTo(200);
        var accepted = getHistory(employeeId, "", token);

        assertError(revise(employeeId, "-5", "Invalid revision", 2, token), 400, "VALIDATION");
        assertError(revise(employeeId, "750000", "Stale revision", 1, token), 409, "STALE_VERSION");
        assertThat(getHistory(employeeId, "", token)).isEqualTo(accepted).containsEntry("totalElements", 2);
    }

    @Test
    void requiresAValidUnrevokedHrTokenAndExposesOnlyReads() throws Exception {
        String token = hrToken(HR_ONE);
        String employeeId = id(register("HIST-AUTH", "600000", "INR", token));
        String path = historyPath(employeeId);
        assertThat(items(getHistory(employeeId, "", token))).hasSize(1);
        assertThat(send(request(path, token).POST(HttpRequest.BodyPublishers.noBody()).build()).statusCode())
                .isEqualTo(405);
        assertError(send(request(path, null).GET().build()), 401, "UNAUTHENTICATED");
        assertError(send(request(path, "invalid-token").GET().build()), 401, "UNAUTHENTICATED");

        String expired = encodeToken(HR_ONE, jwtProperties.requiredScope(), RECORDED_AT.minusSeconds(600),
                RECORDED_AT.minusSeconds(120));
        assertError(send(request(path, expired).GET().build()), 401, "UNAUTHENTICATED");
        Instant now = Instant.now();
        String viewer = encodeToken("viewer", "viewer", now, now.plusSeconds(300));
        assertError(send(request(path, viewer).GET().build()), 403, "FORBIDDEN");

        var logout = send(request("/api/v1/auth/logout", token).POST(HttpRequest.BodyPublishers.noBody()).build());
        assertThat(logout.statusCode()).isEqualTo(204);
        assertError(send(request(path, token).GET().build()), 401, "UNAUTHENTICATED");
    }

    @Test
    void distinguishesMalformedUuidAndUnknownEmployeeFromAnEmptyPage() throws Exception {
        String token = hrToken(HR_ONE);
        var malformed = send(request(historyPath("1-1-1-1-1"), token).GET().build());
        assertError(malformed, 400, "VALIDATION");
        assertFieldError(malformed, "id");
        assertError(send(request(historyPath("00000000-0000-0000-0000-000000000001"), token).GET().build()),
                404, "EMPLOYEE_NOT_FOUND");
        var empty = getHistory(id(register("HIST-BEYOND", "600000", "INR", token)), "?page=1", token);
        assertThat(items(empty)).isEmpty();
        assertThat(empty).containsEntry("totalElements", 1).containsEntry("totalPages", 1);
    }

    @ParameterizedTest
    @CsvSource({"page=-1,page", "page=2.5,page", "page=2147483648,page", "size=0,size",
            "size=-1,size", "size=101,size", "size=abc,size", "size=,size"})
    void rejectsInvalidPaginationWithFieldErrors(String query, String field) throws Exception {
        String path = historyPath("00000000-0000-0000-0000-000000000001");
        var response = send(request(path + "?" + query, hrToken(HR_ONE)).GET().build());

        assertError(response, 400, "VALIDATION");
        assertFieldError(response, field);
    }

    private Map<String, Object> register(String code, String salary, String currency, String token) throws Exception {
        var response = post(EMPLOYEES, """
                {"employeeCode":"%s","displayName":"History employee","country":"IN","department":"ENG",
                 "currency":"%s","annualAmount":"%s"}
                """.formatted(code, currency, salary), token);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        return body(response);
    }

    private HttpResponse<String> revise(String id, String amount, String reason, int version, String token)
            throws Exception {
        return post(EMPLOYEES + "/" + id + "/salary-revisions", """
                {"annualAmount":"%s","reason":"%s","expectedVersion":%d}
                """.formatted(amount, reason, version), token);
    }

    private Map<String, Object> getHistory(String id, String query, String token) throws Exception {
        var response = send(request(historyPath(id) + query, token).GET().build());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return body(response);
    }

    private HttpResponse<String> post(String path, String payload, String token) throws Exception {
        return send(request(path, token).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload)).build());
    }

    private HttpRequest.Builder request(String path, String token) {
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(10));
        return token == null ? builder : builder.header("Authorization", "Bearer " + token);
    }

    private HttpResponse<String> send(HttpRequest request) throws Exception {
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private String hrToken(String actor) {
        Instant now = Instant.now();
        return encodeToken(actor, jwtProperties.requiredScope(), now, now.plusSeconds(900));
    }

    private String encodeToken(String actor, String scope, Instant issuedAt, Instant expiresAt) {
        var claims = JwtClaimsSet.builder().issuer(jwtProperties.issuer()).id(UUID.randomUUID().toString())
                .subject(actor).issuedAt(issuedAt).expiresAt(expiresAt).claim("scope", scope).build();
        return jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }

    private static String historyPath(String id) {
        return EMPLOYEES + "/" + id + "/salary-history";
    }

    private static String id(Map<String, Object> employee) {
        return (String) employee.get("id");
    }

    private static Map<String, Object> body(HttpResponse<String> response) {
        return JsonParserFactory.getJsonParser().parseMap(response.body());
    }

    private static List<Map<?, ?>> items(Map<String, Object> page) {
        var items = new ArrayList<Map<?, ?>>();
        for (Object item : (List<?>) page.get("items")) {
            items.add((Map<?, ?>) item);
        }
        return items;
    }

    private static void assertError(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(body(response)).containsEntry("code", code);
    }

    private static void assertFieldError(HttpResponse<String> response, String field) {
        assertThat(((Map<?, ?>) body(response).get("fieldErrors")).get(field)).isInstanceOf(String.class);
    }

    private static Map<String, Object> opening(String amount, String currency, String actor) {
        var expected = new LinkedHashMap<String, Object>();
        expected.put("version", 1);
        expected.put("previousAmount", null);
        expected.put("newAmount", amount);
        expected.put("currency", currency);
        expected.put("changeAmount", null);
        expected.put("changePercentage", null);
        expected.put("changeType", "INITIAL");
        expected.put("reason", "Starting salary");
        expected.put("changedBy", actor);
        expected.put("changedAt", RECORDED_AT.toString());
        return expected;
    }

    private static Map<String, Object> change(int version, String previous, String next, String currency,
                                              String amount, String percentage, String type, String reason, String actor) {
        return Map.of("version", version, "previousAmount", previous, "newAmount", next, "currency", currency,
                "changeAmount", amount, "changePercentage", percentage, "changeType", type, "reason", reason,
                "changedBy", actor, "changedAt", RECORDED_AT.toString());
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class HistoryClock {
        @Bean
        @Primary
        Clock historyClock() {
            return Clock.fixed(RECORDED_AT, ZoneOffset.UTC);
        }
    }
}
