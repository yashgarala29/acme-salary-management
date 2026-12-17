package com.acme.salary.employee.web;

import java.util.Map;
import java.util.UUID;

import com.acme.salary.employee.application.EditEmployee;
import com.acme.salary.employee.application.EmployeeValidationException;
import tools.jackson.databind.JsonNode;

record EditEmployeeRequest(String displayName, String country, String department, JsonNode expectedVersion) {

    EditEmployee.Command toCommand(UUID id) {
        Integer version = null;
        if (expectedVersion != null && !expectedVersion.isNull()) {
            if (!expectedVersion.isIntegralNumber() || !expectedVersion.canConvertToInt()) {
                throw new EmployeeValidationException(Map.of("expectedVersion", "Expected version must be a positive integer"));
            }
            version = expectedVersion.intValue();
        }
        return new EditEmployee.Command(id, displayName, country, department, version);
    }
}
