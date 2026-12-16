package com.acme.salary.employee.persistence;

import java.util.Objects;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "department")
public class DepartmentEntity {

    @Id
    private String code;

    @Column(nullable = false)
    private String name;

    protected DepartmentEntity() {
    }

    public DepartmentEntity(String code, String name) {
        this.code = Objects.requireNonNull(code, "code must not be null");
        this.name = Objects.requireNonNull(name, "name must not be null");
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }
}
