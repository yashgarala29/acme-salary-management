package com.acme.salary.employee.persistence;

import java.io.Serializable;
import java.util.Objects;

public class SalaryChangeId implements Serializable {

    private static final long serialVersionUID = 1L;

    private String employeeId;
    private int version;

    public SalaryChangeId() {
    }

    public SalaryChangeId(String employeeId, int version) {
        this.employeeId = employeeId;
        this.version = version;
    }

    public String getEmployeeId() {
        return employeeId;
    }

    public int getVersion() {
        return version;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof SalaryChangeId that)) {
            return false;
        }
        return version == that.version && Objects.equals(employeeId, that.employeeId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(employeeId, version);
    }
}
