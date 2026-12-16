package com.acme.salary.reporting.web;

import java.util.List;

import com.acme.salary.reporting.domain.PaySummary;

record PaySummaryResponse(List<Group> groups) {

    static PaySummaryResponse from(List<PaySummary> summaries) {
        return new PaySummaryResponse(summaries.stream().map(Group::from).toList());
    }

    record Group(
            String currency,
            long employeeCount,
            String totalAnnualPay,
            String minAnnualPay,
            String averageAnnualPay,
            String maxAnnualPay) {

        static Group from(PaySummary summary) {
            return new Group(summary.currency(), summary.employeeCount(), summary.totalAnnualPay().toPlainString(),
                    summary.minAnnualPay().toPlainString(), summary.averageAnnualPay().toPlainString(),
                    summary.maxAnnualPay().toPlainString());
        }
    }
}
