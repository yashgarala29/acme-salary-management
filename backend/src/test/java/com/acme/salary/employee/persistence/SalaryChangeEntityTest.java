package com.acme.salary.employee.persistence;

import java.time.Instant;
import java.util.UUID;

import com.acme.salary.employee.domain.AnnualSalary;
import com.acme.salary.employee.domain.Employee;
import com.acme.salary.employee.domain.SalaryChange;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SalaryChangeEntityTest {

    private static final UUID EMPLOYEE_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final Instant CREATED_AT = Instant.parse("2026-01-01T00:00:00.123456789Z");
    private static final Instant REVISED_AT = Instant.parse("2026-02-01T12:34:56.987654321Z");

    @Test
    void mapsOpeningSalaryEntityWithNullPreviousAndToDomain() {
        var salary = AnnualSalary.parse("600000.00", "INR");
        var employee = new Employee(EMPLOYEE_ID, "EMP-1", "Asha", "IN", "ENG", salary, 1, CREATED_AT, CREATED_AT);

        var entity = SalaryChangeEntity.opening(employee, "hr1", "Starting salary");

        assertThat(entity.getEmployeeId()).isEqualTo(EMPLOYEE_ID.toString());
        assertThat(entity.getVersion()).isEqualTo(1);
        assertThat(entity.getPreviousSalaryMinor()).isNull();
        assertThat(entity.getNewSalaryMinor()).isEqualTo(60_000_000L);
        assertThat(entity.getCurrency()).isEqualTo("INR");
        assertThat(entity.getReason()).isEqualTo("Starting salary");
        assertThat(entity.getChangedBy()).isEqualTo("hr1");
        assertThat(entity.getChangedAt()).isEqualTo(CREATED_AT.toString());

        SalaryChange domain = entity.toDomain();
        assertThat(domain.previousSalary()).isNull();
        assertThat(domain.newSalary()).isEqualTo(salary);
        assertThat(domain.changedAt()).isEqualTo(CREATED_AT);
        assertThat(domain.delta().type()).isEqualTo(SalaryChange.ChangeType.INITIAL);
    }

    @Test
    void mapsRevisionEntityWithExactMaxSalaryAndDeltaCalculations() {
        var previous = AnnualSalary.parse("600000.00", "INR");
        var updated = AnnualSalary.parse("99999999999999.99", "INR");
        var employee = new Employee(EMPLOYEE_ID, "EMP-1", "Asha", "IN", "ENG", updated, 2, CREATED_AT, REVISED_AT);

        var entity = SalaryChangeEntity.revision(employee, previous, "hr2", "Promotion");

        assertThat(entity.getPreviousSalaryMinor()).isEqualTo(60_000_000L);
        assertThat(entity.getNewSalaryMinor()).isEqualTo(9_999_999_999_999_999L);

        SalaryChange domain = entity.toDomain();
        assertThat(domain.version()).isEqualTo(2);
        assertThat(domain.previousSalary()).isEqualTo(previous);
        assertThat(domain.newSalary()).isEqualTo(updated);
        assertThat(domain.changedAt()).isEqualTo(REVISED_AT);
        assertThat(domain.delta().type()).isEqualTo(SalaryChange.ChangeType.INCREASE);
    }

    @Test
    void validatesFactoryVersionInvariantsAndCompositeKeyEquality() {
        var salary = AnnualSalary.parse("600000.00", "INR");
        var v2 = new Employee(EMPLOYEE_ID, "EMP-1", "Asha", "IN", "ENG", salary, 2, CREATED_AT, REVISED_AT);
        var v1 = new Employee(EMPLOYEE_ID, "EMP-1", "Asha", "IN", "ENG", salary, 1, CREATED_AT, CREATED_AT);

        assertThatThrownBy(() -> SalaryChangeEntity.opening(v2, "hr1", "Starting salary"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SalaryChangeEntity.revision(v1, salary, "hr1", "Invalid"))
                .isInstanceOf(IllegalArgumentException.class);

        var first = new SalaryChangeId(EMPLOYEE_ID.toString(), 2);
        var same = new SalaryChangeId(EMPLOYEE_ID.toString(), 2);
        var differentVersion = new SalaryChangeId(EMPLOYEE_ID.toString(), 3);
        assertThat(first).isEqualTo(same).hasSameHashCodeAs(same).isNotEqualTo(differentVersion);
    }
}
