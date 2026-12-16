package com.acme.salary.catalog;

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
import java.util.concurrent.CopyOnWriteArrayList;

import com.acme.salary.authentication.application.AccessTokenIssuer;
import com.acme.salary.configuration.security.JwtProperties;
import org.hibernate.cfg.AvailableSettings;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;
import org.springframework.boot.json.JsonParserFactory;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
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
@Import(CatalogIntegrationTest.SqlInspection.class)
@DirtiesContext
class CatalogIntegrationTest {

    private static final String CATALOGS_PATH = "/api/v1/catalogs";

    @TempDir
    static Path databaseDirectory;

    @DynamicPropertySource
    static void configureDatabase(DynamicPropertyRegistry registry) {
        registry.add("ACME_DB_PATH", () -> databaseDirectory.resolve("catalog-test.db").toString());
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private AccessTokenIssuer tokens;

    @Autowired
    private JwtEncoder jwtEncoder;

    @Autowired
    private JwtProperties jwtProperties;

    @Autowired
    private SqlCapture sqlCapture;

    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void returnsAllAuthoritativeCatalogsSortedDeterministically() throws Exception {
        var response = send(request(CATALOGS_PATH, hrToken()).GET().build());
        assertThat(response.statusCode()).isEqualTo(200);

        Map<String, Object> body = body(response);
        assertThat(body).containsOnlyKeys("countries", "currencies", "departments");
        assertThat(options(body, "countries")).containsExactly(
                Map.of("code", "GB", "label", "United Kingdom"),
                Map.of("code", "IN", "label", "India"),
                Map.of("code", "US", "label", "United States"));
        assertThat(options(body, "currencies")).containsExactly(
                Map.of("code", "GBP", "label", "British Pound"),
                Map.of("code", "INR", "label", "Indian Rupee"),
                Map.of("code", "USD", "label", "US Dollar"));
        assertThat(options(body, "departments")).containsExactly(
                Map.of("code", "ENG", "label", "Engineering"),
                Map.of("code", "OPS", "label", "Operations"),
                Map.of("code", "SALES", "label", "Sales"));
    }

    @Test
    void reflectsAdditionalDatabaseDepartmentsWithoutCodeChanges() throws Exception {
        jdbc.update("INSERT INTO department (code, name) VALUES (?, ?)", "FIN", "Finance");
        try {
            var response = send(request(CATALOGS_PATH, hrToken()).GET().build());
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(options(body(response), "departments")).containsExactly(
                    Map.of("code", "ENG", "label", "Engineering"),
                    Map.of("code", "FIN", "label", "Finance"),
                    Map.of("code", "OPS", "label", "Operations"),
                    Map.of("code", "SALES", "label", "Sales"));
        } finally {
            jdbc.update("DELETE FROM department WHERE code = ?", "FIN");
        }
    }

    @Test
    void enforcesJwtAuthenticationAndHrScope() throws Exception {
        assertError(send(request(CATALOGS_PATH, null).GET().build()), 401, "UNAUTHENTICATED");
        assertError(send(request(CATALOGS_PATH, "invalid-token").GET().build()), 401, "UNAUTHENTICATED");

        Instant past = Instant.now().minusSeconds(600);
        String expired = encodeToken("hr1", jwtProperties.requiredScope(), past, past.plusSeconds(60));
        assertError(send(request(CATALOGS_PATH, expired).GET().build()), 401, "UNAUTHENTICATED");

        String viewer = tokens.issue("viewer", Set.of("viewer")).accessToken();
        assertError(send(request(CATALOGS_PATH, viewer).GET().build()), 403, "FORBIDDEN");

        String activeToken = hrToken();
        assertThat(send(request(CATALOGS_PATH, activeToken).GET().build()).statusCode()).isEqualTo(200);
        var logout = send(request("/api/v1/auth/logout", activeToken)
                .POST(HttpRequest.BodyPublishers.noBody()).build());
        assertThat(logout.statusCode()).isEqualTo(204);
        assertError(send(request(CATALOGS_PATH, activeToken).GET().build()), 401, "UNAUTHENTICATED");
    }

    @Test
    void returnedCatalogCodesAreAcceptedAcrossRegistrationDirectoryAndReporting() throws Exception {
        String token = hrToken();
        Map<String, Object> catalogs = body(send(request(CATALOGS_PATH, token).GET().build()));

        String country = code(options(catalogs, "countries"), "US");
        String currency = code(options(catalogs, "currencies"), "INR");
        String department = code(options(catalogs, "departments"), "ENG");

        var created = send(request("/api/v1/employees", token)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("""
                        {"employeeCode":"CAT-CROSS-1","displayName":"Catalog Check","country":"%s",
                         "department":"%s","currency":"%s","annualAmount":"750000.00"}
                        """.formatted(country, department, currency)))
                .build());
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        String createdId = (String) body(created).get("id");

        var directory = send(request("/api/v1/employees?country=%s&department=%s&currency=%s&q=CAT-CROSS-1"
                .formatted(country, department, currency), token).GET().build());
        assertThat(directory.statusCode()).isEqualTo(200);
        assertThat(body(directory)).containsEntry("totalElements", 1);
        assertThat(items(body(directory))).singleElement()
                .satisfies(item -> assertThat(item.get("id")).isEqualTo(createdId));

        var report = send(request("/api/v1/reports/pay-summary?country=%s&department=%s&currency=%s"
                .formatted(country, department, currency), token).GET().build());
        assertThat(report.statusCode()).isEqualTo(200);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> groups = (List<Map<String, Object>>) body(report).get("groups");
        assertThat(groups).singleElement().satisfies(group -> assertThat(group)
                .containsEntry("currency", "INR")
                .containsEntry("employeeCount", 1)
                .containsEntry("totalAnnualPay", "750000.00"));
    }

    @Test
    void executesOnlyOneOrderedDepartmentQueryWithNoEmployeeOrHistoryQueries() throws Exception {
        String token = hrToken();
        List<String> statements = sqlCapture.record(() -> {
            try {
                var response = send(request(CATALOGS_PATH, token).GET().build());
                assertThat(response.statusCode()).isEqualTo(200);
            } catch (Exception ex) {
                throw new IllegalStateException(ex);
            }
        });

        assertThat(statements).singleElement().satisfies(sql -> {
            assertThat(sql).contains("from department ").contains("order by ");
            assertThat(sql).doesNotContain("employee", "salary_change", "app_user");
        });

        var plan = jdbc.queryForList("EXPLAIN QUERY PLAN " + statements.get(0));
        assertThat(plan).singleElement().satisfies(row -> {
            String detail = (String) row.get("detail");
            assertThat(detail).contains("sqlite_autoindex_department_1");
            assertThat(detail).doesNotContain("TEMP B-TREE");
        });
    }

    private String hrToken() {
        return tokens.issue("hr1", Set.of(jwtProperties.requiredScope())).accessToken();
    }

    private String encodeToken(String actor, String scope, Instant issuedAt, Instant expiresAt) {
        var claims = JwtClaimsSet.builder()
                .issuer(jwtProperties.issuer())
                .id(UUID.randomUUID().toString())
                .subject(actor)
                .issuedAt(issuedAt)
                .expiresAt(expiresAt)
                .claim("scope", scope)
                .build();
        return jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }

    private HttpRequest.Builder request(String path, String token) {
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(10));
        return token == null ? builder : builder.header("Authorization", "Bearer " + token);
    }

    private HttpResponse<String> send(HttpRequest request) throws Exception {
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static Map<String, Object> body(HttpResponse<String> response) {
        return JsonParserFactory.getJsonParser().parseMap(response.body());
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> options(Map<String, Object> body, String key) {
        return (List<Map<String, Object>>) body.get(key);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> items(Map<String, Object> body) {
        return (List<Map<String, Object>>) body.get("items");
    }

    private static String code(List<Map<String, Object>> entries, String expectedCode) {
        return entries.stream()
                .map(entry -> (String) entry.get("code"))
                .filter(expectedCode::equals)
                .findFirst()
                .orElseThrow();
    }

    private static void assertError(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(body(response)).containsEntry("code", code);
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

        private final List<String> statements = new CopyOnWriteArrayList<>();
        private volatile boolean recording;

        List<String> record(Runnable task) {
            statements.clear();
            recording = true;
            try {
                task.run();
                return List.copyOf(statements);
            } finally {
                recording = false;
            }
        }

        @Override
        public String inspect(String sql) {
            if (recording) {
                statements.add(sql);
            }
            return sql;
        }
    }
}
