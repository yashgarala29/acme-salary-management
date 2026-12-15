package com.acme.salary.employee.web;

import java.util.Map;

import com.acme.salary.employee.application.EmployeeValidationException;
import com.acme.salary.employee.application.RegisterEmployee.Registration;
import tools.jackson.databind.JsonNode;

record RegisterEmployeeRequest(
        String employeeCode,
        String displayName,
        String country,
        String department,
        String currency,
        JsonNode annualAmount) {

    Registration toRegistration() {
        if (annualAmount != null && !annualAmount.isNull() && !annualAmount.isString()) {
            throw new EmployeeValidationException(Map.of("annualAmount", "Annual salary must be a JSON string"));
        }
        String amount = annualAmount == null || annualAmount.isNull() ? null : annualAmount.stringValue();
        return new Registration(employeeCode, displayName, country, department, currency, amount);
    }
}
