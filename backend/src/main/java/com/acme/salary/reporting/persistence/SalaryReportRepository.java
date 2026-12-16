package com.acme.salary.reporting.persistence;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.acme.salary.reporting.application.PaySummaryCriteria;
import com.acme.salary.reporting.domain.PaySummary;
import com.acme.salary.reporting.domain.PaySummaryAccumulator;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class SalaryReportRepository {

    private final JdbcClient jdbc;

    public SalaryReportRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<PaySummary> summarize(PaySummaryCriteria criteria) {
        var conditions = new ArrayList<String>();
        var parameters = new HashMap<String, Object>();
        addFilter(conditions, parameters, "country_code = :country", "country", criteria.country());
        addFilter(conditions, parameters, "department_code = :department", "department", criteria.department());
        addFilter(conditions, parameters, "currency = :currency", "currency", criteria.currency());
        String sql = "SELECT currency, annual_salary_minor FROM employee"
                + (conditions.isEmpty() ? "" : " WHERE " + String.join(" AND ", conditions));
        var accumulator = new PaySummaryAccumulator();
        // JdbcClient owns the ResultSet, statement and connection lifecycle for this callback.
        jdbc.sql(sql).params(parameters).query((RowCallbackHandler) row ->
                accumulator.add(row.getString("currency"), row.getLong("annual_salary_minor")));
        return accumulator.summaries();
    }

    private static void addFilter(
            List<String> conditions, Map<String, Object> parameters, String condition, String name, String value) {
        if (value != null) {
            conditions.add(condition);
            parameters.put(name, value);
        }
    }
}
