package com.acme.salary.employee.persistence;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class DepartmentRepository {

    private final JdbcClient jdbc;

    public DepartmentRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public boolean existsByCode(String code) {
        return jdbc.sql("SELECT 1 FROM department WHERE code = :code")
                .param("code", code)
                .query(Integer.class)
                .optional()
                .isPresent();
    }
}
