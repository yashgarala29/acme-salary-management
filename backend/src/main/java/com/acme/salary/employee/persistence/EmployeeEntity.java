package com.acme.salary.employee.persistence;

import java.time.Instant;
import java.util.UUID;

import com.acme.salary.employee.domain.AnnualSalary;
import com.acme.salary.employee.domain.Employee;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "employee")
public class EmployeeEntity {

    @Id
    @JdbcTypeCode(SqlTypes.VARCHAR)
    private UUID id;
    @Column(name = "employee_code", nullable = false, unique = true)
    private String employeeCode;
    @Column(name = "display_name", nullable = false)
    private String displayName;
    @Column(name = "country_code", nullable = false)
    private String countryCode;
    @Column(name = "department_code", nullable = false)
    private String departmentCode;
    @Column(nullable = false)
    private String currency;
    @Column(name = "annual_salary_minor", nullable = false)
    private long annualSalaryMinor;
    @Version
    @Column(nullable = false)
    private Integer version;
    @Column(name = "created_at", nullable = false, updatable = false)
    private String createdAt;
    @Column(name = "updated_at", nullable = false)
    private String updatedAt;

    protected EmployeeEntity() {
    }

    public EmployeeEntity(Employee employee) {
        id = employee.id();
        employeeCode = employee.employeeCode();
        displayName = employee.displayName();
        countryCode = employee.country();
        departmentCode = employee.department();
        currency = employee.salary().currency();
        annualSalaryMinor = employee.salary().minorUnits();
        version = employee.version();
        createdAt = employee.createdAt().toString();
        updatedAt = employee.updatedAt().toString();
    }

    public static EmployeeEntity forRegistration(Employee employee) {
        if (employee.version() != 1) {
            throw new IllegalArgumentException("New employees must start at version 1");
        }
        var entity = new EmployeeEntity(employee);
        entity.version = null;
        return entity;
    }

    @PrePersist
    private void initializeVersion() {
        version = 1;
    }

    public Employee toDomain() {
        return new Employee(id, employeeCode, displayName, countryCode, departmentCode,
                AnnualSalary.fromMinorUnits(annualSalaryMinor, currency), version,
                Instant.parse(createdAt), Instant.parse(updatedAt));
    }

    public void reviseSalary(AnnualSalary salary, Instant timestamp) {
        annualSalaryMinor = salary.minorUnits();
        updatedAt = timestamp.toString();
    }

    public void editProfile(String name, String country, String department, Instant timestamp) {
        displayName = name;
        countryCode = country;
        departmentCode = department;
        updatedAt = timestamp.toString();
    }
}
