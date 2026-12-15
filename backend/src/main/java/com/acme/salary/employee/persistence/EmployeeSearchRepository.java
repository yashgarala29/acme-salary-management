package com.acme.salary.employee.persistence;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.acme.salary.employee.application.EmployeeSearchCriteria;
import com.acme.salary.employee.application.EmployeeSearchCriteria.Sort;
import com.acme.salary.employee.application.PageResult;
import com.acme.salary.employee.domain.Employee;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class EmployeeSearchRepository {

    private final JdbcClient jdbc;

    public EmployeeSearchRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public PageResult<Employee> search(EmployeeSearchCriteria criteria) {
        var conditions = new ArrayList<String>();
        var parameters = new HashMap<String, Object>();
        if (criteria.search() != null) {
            conditions.add("(employee_code LIKE :q ESCAPE '!' OR display_name LIKE :q ESCAPE '!')");
            parameters.put("q", literalSubstring(criteria.search()));
        }
        addFilter(conditions, parameters, "country_code = :country", "country", criteria.country());
        addFilter(conditions, parameters, "department_code = :department", "department", criteria.department());
        addFilter(conditions, parameters, "currency = :currency", "currency", criteria.currency());
        addFilter(conditions, parameters, "annual_salary_minor >= :minimum", "minimum", criteria.minSalaryMinor());
        addFilter(conditions, parameters, "annual_salary_minor <= :maximum", "maximum", criteria.maxSalaryMinor());

        String from = conditions.isEmpty()
                ? " FROM employee"
                : " FROM employee WHERE " + String.join(" AND ", conditions);
        long total = jdbc.sql("SELECT COUNT(*)" + from).params(parameters).query(Long.class).single();
        var pagination = criteria.pagination();
        if (pagination.offset() >= total) {
            return new PageResult<>(List.of(), pagination, total);
        }
        var items = jdbc.sql("SELECT " + EmployeeRowMapper.COLUMNS + from
                        + orderBy(criteria) + " LIMIT :limit OFFSET :offset")
                .params(parameters)
                .param("limit", pagination.size())
                .param("offset", pagination.offset())
                .query(EmployeeRowMapper.INSTANCE)
                .list();
        return new PageResult<>(items, pagination, total);
    }

    private static void addFilter(
            List<String> conditions, Map<String, Object> parameters, String condition, String name, Object value) {
        if (value != null) {
            conditions.add(condition);
            parameters.put(name, value);
        }
    }

    private static String literalSubstring(String query) {
        return "%" + query.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    }

    private static String orderBy(EmployeeSearchCriteria criteria) {
        String column = switch (criteria.sort()) {
            case EMPLOYEE_CODE -> "employee_code";
            case DISPLAY_NAME -> "display_name COLLATE NOCASE";
            case COUNTRY -> "country_code";
            case DEPARTMENT -> "department_code";
            case ANNUAL_AMOUNT -> "annual_salary_minor";
            // Instant.toString() omits the fraction on whole seconds. Drop the UTC suffix before comparing.
            case CREATED_AT -> "rtrim(created_at, 'Z')";
            case UPDATED_AT -> "rtrim(updated_at, 'Z')";
        };
        String direction = criteria.direction().name();
        String order = " ORDER BY " + column + " " + direction;
        return criteria.sort() == Sort.EMPLOYEE_CODE ? order : order + ", employee_code " + direction;
    }
}
