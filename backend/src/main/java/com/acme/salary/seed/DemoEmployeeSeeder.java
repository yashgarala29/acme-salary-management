package com.acme.salary.seed;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.acme.salary.employee.domain.Employee;
import com.acme.salary.employee.domain.SalaryChange;
import com.acme.salary.employee.domain.SupportedCountry;
import com.acme.salary.employee.persistence.DepartmentRepository;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Atomically seeds deterministic demo employees and their opening salary histories using JDBC batches.
 */
@Service
public class DemoEmployeeSeeder {

    public static final int BATCH_SIZE = 500;

    private static final String INSERT_EMPLOYEE_SQL = """
            INSERT INTO employee (
                id, employee_code, display_name, country_code, department_code,
                currency, annual_salary_minor, version, created_at, updated_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private static final String INSERT_OPENING_HISTORY_SQL = """
            INSERT INTO salary_change (
                employee_id, version, previous_salary_minor, new_salary_minor,
                currency, reason, changed_by, changed_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private final JdbcTemplate jdbcTemplate;
    private final NamedParameterJdbcTemplate namedJdbc;
    private final DepartmentRepository departments;
    private final DemoEmployeeGenerator generator;

    public DemoEmployeeSeeder(
            JdbcTemplate jdbcTemplate,
            NamedParameterJdbcTemplate namedJdbc,
            DepartmentRepository departments,
            DemoEmployeeGenerator generator) {
        this.jdbcTemplate = jdbcTemplate;
        this.namedJdbc = namedJdbc;
        this.departments = departments;
        this.generator = generator;
    }

    @Transactional
    public DemoSeedResult seed() {
        return seed(generator.generateAll());
    }

    @Transactional
    public DemoSeedResult seed(List<Employee> employees) {
        long startNanos = System.nanoTime();
        validateRequiredDepartments(employees);
        seedHrAccounts();

        int inserted = 0;
        int skipped = 0;
        int openingHistoryInserted = 0;

        for (int from = 0; from < employees.size(); from += BATCH_SIZE) {
            int to = Math.min(from + BATCH_SIZE, employees.size());
            List<Employee> batch = employees.subList(from, to);

            BatchClassification classification = classifyBatch(batch);
            skipped += classification.matchedIds().size();
            attributeLegacySeedHistory(batch, classification.matchedIds());

            if (!classification.toInsert().isEmpty()) {
                insertEmployeesBatch(classification.toInsert());
                insertOpeningHistoryBatch(classification.toInsert());
                inserted += classification.toInsert().size();
                openingHistoryInserted += classification.toInsert().size();
            }
        }

        Duration elapsed = Duration.ofNanos(System.nanoTime() - startNanos);
        return new DemoSeedResult(
                employees.size(),
                inserted,
                skipped,
                openingHistoryInserted,
                inserted + skipped,
                elapsed,
                countByCountry(employees),
                countByDepartment(employees));
    }

    private void seedHrAccounts() {
        jdbcTemplate.execute((ConnectionCallback<Void>) connection -> {
            new ResourceDatabasePopulator(new ClassPathResource("db/seed/demo_hr_accounts.sql"))
                    .populate(connection);
            return null;
        });
    }

    private static String seedActor(Employee employee) {
        // Stable across batching, partial seeds and reruns, with 38/1/1 actors in every 40 rows.
        int index = Integer.parseInt(employee.employeeCode().substring("DEMO-".length()));
        return switch (index % 40) {
            case 39 -> "hr2";
            case 0 -> "hr3";
            default -> "hr1";
        };
    }

    private void attributeLegacySeedHistory(List<Employee> batch, List<String> matchedIds) {
        if (matchedIds.isEmpty()) {
            return;
        }
        var existingIds = new HashSet<>(matchedIds);
        var existing = batch.stream().filter(employee -> existingIds.contains(employee.id().toString())).toList();
        // Backfill only the original synthetic opening event. Real HR events and all revisions stay intact.
        jdbcTemplate.batchUpdate("""
                UPDATE salary_change SET changed_by = ?
                WHERE employee_id = ? AND version = 1 AND changed_by = 'demo-seeder'
                  AND previous_salary_minor IS NULL AND reason = 'Starting salary'
                  AND new_salary_minor = ? AND currency = ? AND changed_at = ?
                """, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement statement, int index) throws SQLException {
                Employee employee = existing.get(index);
                statement.setString(1, seedActor(employee));
                statement.setString(2, employee.id().toString());
                statement.setLong(3, employee.salary().minorUnits());
                statement.setString(4, employee.salary().currency());
                statement.setString(5, employee.createdAt().toString());
            }

            @Override
            public int getBatchSize() {
                return existing.size();
            }
        });
    }

    private void validateRequiredDepartments(List<Employee> employees) {
        Set<String> requiredDepartments = employees.stream()
                .map(Employee::department)
                .collect(Collectors.toCollection(HashSet::new));
        for (String department : requiredDepartments) {
            if (!departments.existsByCode(department)) {
                throw new IllegalStateException("Missing required department for demo seed: " + department);
            }
        }
    }

    private BatchClassification classifyBatch(List<Employee> batch) {
        List<String> codes = batch.stream().map(Employee::employeeCode).toList();
        List<String> ids = batch.stream().map(employee -> employee.id().toString()).toList();

        Map<String, String> existingIdByCode = new HashMap<>();
        namedJdbc.query(
                "SELECT employee_code, id FROM employee WHERE employee_code IN (:codes)",
                new MapSqlParameterSource("codes", codes),
                rs -> {
                    existingIdByCode.put(rs.getString("employee_code"), rs.getString("id"));
                });

        Map<String, String> existingCodeById = new HashMap<>();
        namedJdbc.query(
                "SELECT id, employee_code FROM employee WHERE id IN (:ids)",
                new MapSqlParameterSource("ids", ids),
                rs -> {
                    existingCodeById.put(rs.getString("id"), rs.getString("employee_code"));
                });

        var toInsert = new ArrayList<Employee>(batch.size());
        var matchedIds = new ArrayList<String>(batch.size());

        for (Employee candidate : batch) {
            String expectedId = candidate.id().toString();
            String existingId = existingIdByCode.get(candidate.employeeCode());
            String existingCode = existingCodeById.get(expectedId);

            if (existingId != null && !existingId.equals(expectedId)) {
                throw new IllegalStateException(
                        "Seed identity conflict for employee code " + candidate.employeeCode()
                                + ": existing UUID does not match deterministic seed identity");
            }
            if (existingCode != null && !existingCode.equals(candidate.employeeCode())) {
                throw new IllegalStateException(
                        "Seed identity conflict for deterministic UUID " + expectedId
                                + ": already assigned to employee code " + existingCode);
            }
            if (existingId != null) {
                matchedIds.add(expectedId);
            } else {
                toInsert.add(candidate);
            }
        }

        if (!matchedIds.isEmpty()) {
            verifyOpeningHistoryExists(matchedIds);
        }

        return new BatchClassification(toInsert, matchedIds);
    }

    private void verifyOpeningHistoryExists(List<String> matchedIds) {
        Set<String> withOpeningHistory = new HashSet<>(namedJdbc.queryForList(
                "SELECT employee_id FROM salary_change WHERE version = 1 AND employee_id IN (:ids)",
                new MapSqlParameterSource("ids", matchedIds),
                String.class));
        for (String id : matchedIds) {
            if (!withOpeningHistory.contains(id)) {
                throw new IllegalStateException(
                        "Inconsistent existing seed record: missing opening salary history for employee " + id);
            }
        }
    }

    private void insertEmployeesBatch(List<Employee> batch) {
        int[] counts = jdbcTemplate.batchUpdate(INSERT_EMPLOYEE_SQL, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int index) throws SQLException {
                Employee employee = batch.get(index);
                ps.setString(1, employee.id().toString());
                ps.setString(2, employee.employeeCode());
                ps.setString(3, employee.displayName());
                ps.setString(4, employee.country());
                ps.setString(5, employee.department());
                ps.setString(6, employee.salary().currency());
                ps.setLong(7, employee.salary().minorUnits());
                ps.setInt(8, employee.version());
                ps.setString(9, employee.createdAt().toString());
                ps.setString(10, employee.updatedAt().toString());
            }

            @Override
            public int getBatchSize() {
                return batch.size();
            }
        });
        verifyBatchUpdatedAllRows(counts, "employee");
    }

    private void insertOpeningHistoryBatch(List<Employee> batch) {
        int[] counts = jdbcTemplate.batchUpdate(INSERT_OPENING_HISTORY_SQL, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int index) throws SQLException {
                Employee employee = batch.get(index);
                ps.setString(1, employee.id().toString());
                ps.setInt(2, employee.version());
                ps.setNull(3, Types.BIGINT);
                ps.setLong(4, employee.salary().minorUnits());
                ps.setString(5, employee.salary().currency());
                ps.setString(6, SalaryChange.STARTING_SALARY_REASON);
                ps.setString(7, seedActor(employee));
                ps.setString(8, employee.createdAt().toString());
            }

            @Override
            public int getBatchSize() {
                return batch.size();
            }
        });
        verifyBatchUpdatedAllRows(counts, "salary_change");
    }

    private static void verifyBatchUpdatedAllRows(int[] counts, String table) {
        for (int count : counts) {
            if (count != 1) {
                throw new IllegalStateException("Unexpected JDBC batch insert count for " + table + ": " + count);
            }
        }
    }

    private static Map<String, Integer> countByCountry(List<Employee> employees) {
        var counts = new LinkedHashMap<String, Integer>();
        for (SupportedCountry country : List.of(SupportedCountry.IN, SupportedCountry.US, SupportedCountry.GB)) {
            counts.put(country.code(), 0);
        }
        for (Employee employee : employees) {
            counts.merge(employee.country(), 1, Integer::sum);
        }
        counts.values().removeIf(count -> count == 0);
        return counts;
    }

    private static Map<String, Integer> countByDepartment(List<Employee> employees) {
        var counts = new LinkedHashMap<String, Integer>();
        for (String department : List.of("ENG", "OPS", "SALES")) {
            counts.put(department, 0);
        }
        for (Employee employee : employees) {
            counts.merge(employee.department(), 1, Integer::sum);
        }
        counts.values().removeIf(count -> count == 0);
        return counts;
    }

    private record BatchClassification(List<Employee> toInsert, List<String> matchedIds) {}
}
