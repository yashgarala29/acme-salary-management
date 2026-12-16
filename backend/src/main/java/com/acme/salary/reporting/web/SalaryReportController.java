package com.acme.salary.reporting.web;

import com.acme.salary.reporting.application.GetPaySummary;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/reports")
class SalaryReportController {

    private final GetPaySummary getPaySummary;

    SalaryReportController(GetPaySummary getPaySummary) {
        this.getPaySummary = getPaySummary;
    }

    @GetMapping("/pay-summary")
    PaySummaryResponse get(
            @RequestParam(name = "country", required = false) String country,
            @RequestParam(name = "department", required = false) String department,
            @RequestParam(name = "currency", required = false) String currency) {
        return PaySummaryResponse.from(getPaySummary.get(country, department, currency));
    }
}
