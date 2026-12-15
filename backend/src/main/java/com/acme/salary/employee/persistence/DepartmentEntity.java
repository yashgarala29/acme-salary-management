package com.acme.salary.employee.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "department")
class DepartmentEntity {

    @Id
    private String code;

    @Column(nullable = false)
    private String name;

    protected DepartmentEntity() {
    }
}
