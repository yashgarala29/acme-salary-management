package com.acme.salary.seed;

import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Execution statistics and formatted summary for a demonstration employee seed run.
 */
public record DemoSeedResult(
        int requestedEmployees,
        int insertedEmployees,
        int skippedEmployees,
        int openingHistoryInserted,
        int totalDemoEmployees,
        Duration executionTime,
        Map<String, Integer> countryDistribution,
        Map<String, Integer> departmentDistribution) {

    public DemoSeedResult {
        countryDistribution = countryDistribution == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(countryDistribution));
        departmentDistribution = departmentDistribution == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(departmentDistribution));
    }

    public String formatSummary() {
        var builder = new StringBuilder();
        builder.append("ACME demonstration seed completed\n\n");
        builder.append("Requested employees: ").append(requestedEmployees).append('\n');
        builder.append("Inserted employees: ").append(insertedEmployees).append('\n');
        builder.append("Skipped employees: ").append(skippedEmployees).append('\n');
        builder.append("Opening history inserted: ").append(openingHistoryInserted).append('\n');
        builder.append("Total demo employees: ").append(totalDemoEmployees).append('\n');
        builder.append("Execution time: ").append(executionTime.toMillis()).append(" ms\n\n");
        builder.append("Country distribution:\n");
        countryDistribution.forEach((country, count) ->
                builder.append(country).append(": ").append(count).append('\n'));
        builder.append('\n').append("Department distribution:\n");
        departmentDistribution.forEach((department, count) ->
                builder.append(department).append(": ").append(count).append('\n'));
        return builder.toString();
    }
}
