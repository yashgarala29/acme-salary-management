package com.acme.salary.seed;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.acme.salary.employee.domain.AnnualSalary;
import com.acme.salary.employee.domain.Employee;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DemoEmployeeGeneratorTest {

    private final DemoEmployeeGenerator generator = new DemoEmployeeGenerator();

    @Test
    void generatesTenThousandDeterministicEmployeesWithExactDistributionsAndRanges() {
        List<Employee> firstRun = generator.generateAll();
        List<Employee> secondRun = generator.generateAll();

        assertThat(firstRun).hasSize(10_000).isEqualTo(secondRun);
        assertThat(firstRun.get(0).employeeCode()).isEqualTo("DEMO-00001");
        assertThat(firstRun.get(9_999).employeeCode()).isEqualTo("DEMO-10000");

        var seenCodes = new HashSet<String>(10_000);
        var seenIds = new HashSet<UUID>(10_000);
        var countryCounts = new HashMap<String, Integer>();
        var departmentCounts = new HashMap<String, Integer>();
        var matrixCounts = new HashMap<String, Integer>();
        var distinctSalaries = new HashSet<Long>();
        boolean hasFractionalSalary = false;

        for (int i = 0; i < firstRun.size(); i++) {
            Employee employee = firstRun.get(i);
            int expectedIndex = i + 1;
            String expectedCode = DemoEmployeeGenerator.employeeCodeFor(expectedIndex);

            assertThat(employee.employeeCode()).isEqualTo(expectedCode);
            assertThat(seenCodes.add(employee.employeeCode())).isTrue();
            assertThat(employee.id()).isEqualTo(DemoEmployeeGenerator.deterministicUuid(expectedCode));
            assertThat(seenIds.add(employee.id())).isTrue();

            assertThat(Employee.supportsCountry(employee.country())).isTrue();
            assertThat(AnnualSalary.supportsCurrency(employee.salary().currency())).isTrue();
            assertThat(employee.displayName()).isNotBlank().contains(" ");
            assertThat(employee.displayName().codePointCount(0, employee.displayName().length())).isBetween(3, 100);
            assertThat(employee.displayName().indexOf(0)).isNegative();

            assertThat(employee.version()).isEqualTo(1);
            assertThat(employee.createdAt()).isEqualTo(Instant.parse("2026-01-01T00:00:00Z").plusSeconds(expectedIndex));
            assertThat(employee.updatedAt()).isEqualTo(employee.createdAt());

            assertExpectedCurrencyAndSalaryRange(employee);
            if (employee.salary().minorUnits() % 100 != 0) {
                hasFractionalSalary = true;
            }
            distinctSalaries.add(employee.salary().minorUnits());

            countryCounts.merge(employee.country(), 1, Integer::sum);
            departmentCounts.merge(employee.department(), 1, Integer::sum);
            matrixCounts.merge(employee.country() + ":" + employee.department(), 1, Integer::sum);
        }

        assertThat(hasFractionalSalary).isTrue();
        assertThat(distinctSalaries.size()).isLessThan(10_000);

        assertThat(countryCounts).containsExactlyInAnyOrderEntriesOf(Map.of(
                "IN", 5_000,
                "US", 3_000,
                "GB", 2_000));
        assertThat(departmentCounts).containsExactlyInAnyOrderEntriesOf(Map.of(
                "ENG", 5_000,
                "OPS", 3_000,
                "SALES", 2_000));
        assertThat(matrixCounts).containsExactlyInAnyOrderEntriesOf(Map.of(
                "IN:ENG", 2_500,
                "IN:OPS", 1_500,
                "IN:SALES", 1_000,
                "US:ENG", 1_500,
                "US:OPS", 900,
                "US:SALES", 600,
                "GB:ENG", 1_000,
                "GB:OPS", 600,
                "GB:SALES", 400));
    }

    @Test
    void formatsExecutionSummaryWithoutIndividualSalaryData() {
        var result = new DemoSeedResult(
                10_000, 10_000, 0, 10_000, 10_000, Duration.ofMillis(245),
                Map.of("IN", 5_000, "US", 3_000, "GB", 2_000),
                Map.of("ENG", 5_000, "OPS", 3_000, "SALES", 2_000));

        String summary = result.formatSummary();

        assertThat(summary)
                .contains("ACME demonstration seed completed")
                .contains("Requested employees: 10000")
                .contains("Inserted employees: 10000")
                .contains("Skipped employees: 0")
                .contains("Opening history inserted: 10000")
                .contains("Total demo employees: 10000")
                .contains("Execution time: 245 ms")
                .contains("IN: 5000")
                .contains("US: 3000")
                .contains("GB: 2000")
                .contains("ENG: 5000")
                .contains("OPS: 3000")
                .contains("SALES: 2000");
    }

    private static void assertExpectedCurrencyAndSalaryRange(Employee employee) {
        long minorUnits = employee.salary().minorUnits();
        String currency = employee.salary().currency();
        switch (employee.country() + ":" + employee.department()) {
            case "IN:ENG" -> {
                assertThat(currency).isEqualTo("INR");
                assertThat(minorUnits).isBetween(60_000_000L, 500_000_000L);
            }
            case "IN:OPS" -> {
                assertThat(currency).isEqualTo("INR");
                assertThat(minorUnits).isBetween(30_000_000L, 200_000_000L);
            }
            case "IN:SALES" -> {
                assertThat(currency).isEqualTo("INR");
                assertThat(minorUnits).isBetween(40_000_000L, 300_000_000L);
            }
            case "US:ENG" -> {
                assertThat(currency).isEqualTo("USD");
                assertThat(minorUnits).isBetween(7_000_000L, 25_000_000L);
            }
            case "US:OPS" -> {
                assertThat(currency).isEqualTo("USD");
                assertThat(minorUnits).isBetween(4_000_000L, 13_000_000L);
            }
            case "US:SALES" -> {
                assertThat(currency).isEqualTo("USD");
                assertThat(minorUnits).isBetween(5_000_000L, 18_000_000L);
            }
            case "GB:ENG" -> {
                assertThat(currency).isEqualTo("GBP");
                assertThat(minorUnits).isBetween(4_000_000L, 15_000_000L);
            }
            case "GB:OPS" -> {
                assertThat(currency).isEqualTo("GBP");
                assertThat(minorUnits).isBetween(2_500_000L, 9_000_000L);
            }
            case "GB:SALES" -> {
                assertThat(currency).isEqualTo("GBP");
                assertThat(minorUnits).isBetween(3_000_000L, 12_000_000L);
            }
            default -> throw new AssertionError("Unexpected segment: " + employee);
        }
    }
}
