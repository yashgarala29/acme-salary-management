package com.acme.salary.employee.persistence;

import java.time.Instant;
import java.util.Objects;

import com.acme.salary.employee.domain.AnnualSalary;
import com.acme.salary.employee.domain.Employee;
import com.acme.salary.employee.domain.SalaryChange;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "salary_change")
@IdClass(SalaryChangeId.class)
public class SalaryChangeEntity {

    @Id
    @Column(name = "employee_id", nullable = false, updatable = false)
    private String employeeId;

    @Id
    @Column(nullable = false, updatable = false)
    private int version;

    @Column(name = "previous_salary_minor", updatable = false)
    private Long previousSalaryMinor;

    @Column(name = "new_salary_minor", nullable = false, updatable = false)
    private long newSalaryMinor;

    @Column(nullable = false, updatable = false)
    private String currency;

    @Column(nullable = false, updatable = false)
    private String reason;

    @Column(name = "changed_by", nullable = false, updatable = false)
    private String changedBy;

    @Column(name = "changed_at", nullable = false, updatable = false)
    private String changedAt;

    protected SalaryChangeEntity() {
    }

    private SalaryChangeEntity(
            String employeeId,
            int version,
            Long previousSalaryMinor,
            long newSalaryMinor,
            String currency,
            String reason,
            String changedBy,
            String changedAt) {
        this.employeeId = Objects.requireNonNull(employeeId, "employeeId must not be null");
        this.version = version;
        this.previousSalaryMinor = previousSalaryMinor;
        this.newSalaryMinor = newSalaryMinor;
        this.currency = Objects.requireNonNull(currency, "currency must not be null");
        this.reason = Objects.requireNonNull(reason, "reason must not be null");
        this.changedBy = Objects.requireNonNull(changedBy, "changedBy must not be null");
        this.changedAt = Objects.requireNonNull(changedAt, "changedAt must not be null");
    }

    public static SalaryChangeEntity opening(Employee employee, String actor, String reason) {
        Objects.requireNonNull(employee, "employee must not be null");
        if (employee.version() != 1) {
            throw new IllegalArgumentException("Opening salary history must start at version 1");
        }
        return new SalaryChangeEntity(
                employee.id().toString(),
                employee.version(),
                null,
                employee.salary().minorUnits(),
                employee.salary().currency(),
                reason,
                actor,
                employee.createdAt().toString());
    }

    public static SalaryChangeEntity revision(
            Employee revised, AnnualSalary previousSalary, String actor, String reason) {
        Objects.requireNonNull(revised, "revised employee must not be null");
        Objects.requireNonNull(previousSalary, "previousSalary must not be null");
        if (revised.version() <= 1) {
            throw new IllegalArgumentException("Salary revision history requires version greater than 1");
        }
        return new SalaryChangeEntity(
                revised.id().toString(),
                revised.version(),
                previousSalary.minorUnits(),
                revised.salary().minorUnits(),
                revised.salary().currency(),
                reason,
                actor,
                revised.updatedAt().toString());
    }

    public SalaryChange toDomain() {
        AnnualSalary previous = previousSalaryMinor == null
                ? null
                : AnnualSalary.fromMinorUnits(previousSalaryMinor, currency);
        return new SalaryChange(
                version,
                previous,
                AnnualSalary.fromMinorUnits(newSalaryMinor, currency),
                reason,
                changedBy,
                Instant.parse(changedAt));
    }

    public String getEmployeeId() {
        return employeeId;
    }

    public int getVersion() {
        return version;
    }

    public Long getPreviousSalaryMinor() {
        return previousSalaryMinor;
    }

    public long getNewSalaryMinor() {
        return newSalaryMinor;
    }

    public String getCurrency() {
        return currency;
    }

    public String getReason() {
        return reason;
    }

    public String getChangedBy() {
        return changedBy;
    }

    public String getChangedAt() {
        return changedAt;
    }
}
