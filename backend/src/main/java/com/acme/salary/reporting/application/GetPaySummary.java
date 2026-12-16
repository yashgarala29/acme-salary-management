package com.acme.salary.reporting.application;

import java.util.LinkedHashMap;
import java.util.List;

import com.acme.salary.employee.application.EmployeeValidationException;
import com.acme.salary.employee.domain.AnnualSalary;
import com.acme.salary.employee.domain.Employee;
import com.acme.salary.employee.persistence.DepartmentRepository;
import com.acme.salary.reporting.domain.PaySummary;
import com.acme.salary.reporting.persistence.SalaryReportRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GetPaySummary {

    private final SalaryReportRepository reports;
    private final DepartmentRepository departments;

    public GetPaySummary(SalaryReportRepository reports, DepartmentRepository departments) {
        this.reports = reports;
        this.departments = departments;
    }

    @Transactional(readOnly = true)
    public List<PaySummary> get(String country, String department, String currency) {
        var errors = new LinkedHashMap<String, String>();
        if (country != null && !Employee.supportsCountry(country)) {
            errors.put("country", "Country must be IN, US, or GB");
        }
        if (currency != null && !AnnualSalary.supportsCurrency(currency)) {
            errors.put("currency", "Currency must be INR, USD, or GBP");
        }
        if (department != null && (department.isBlank() || !departments.existsByCode(department))) {
            errors.put("department", "Choose an existing department");
        }
        if (!errors.isEmpty()) {
            throw new EmployeeValidationException(errors);
        }
        return reports.summarize(new PaySummaryCriteria(country, department, currency));
    }
}
