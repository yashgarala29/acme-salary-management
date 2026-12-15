package com.acme.salary.employee.web;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import com.acme.salary.employee.application.EmployeeValidationException;
import com.acme.salary.employee.application.ReviseSalary.Command;
import tools.jackson.databind.JsonNode;

record ReviseSalaryRequest(JsonNode annualAmount, JsonNode reason, JsonNode expectedVersion) {

    Command toCommand(UUID employeeId) {
        var errors = new LinkedHashMap<String, String>();
        String amount = readString(annualAmount, "annualAmount", "Annual salary must be a JSON string", errors);
        String note = readString(reason, "reason", "Reason must be a JSON string", errors);
        Integer version = null;
        if (expectedVersion != null && !expectedVersion.isNull()) {
            if (expectedVersion.isIntegralNumber() && expectedVersion.canConvertToInt()) {
                version = expectedVersion.intValue();
            } else {
                errors.put("expectedVersion", "Expected version must be a positive integer");
            }
        }
        if (!errors.isEmpty()) {
            throw new EmployeeValidationException(errors);
        }
        return new Command(employeeId, amount, note, version);
    }

    private static String readString(JsonNode value, String field, String message, Map<String, String> errors) {
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isString()) {
            errors.put(field, message);
            return null;
        }
        return value.stringValue();
    }
}
