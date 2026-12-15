package com.acme.salary.employee.domain;

import java.math.BigDecimal;
import java.time.Instant;

import com.acme.salary.employee.domain.SalaryChange.ChangeType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class SalaryChangeTest {

    private static final Instant RECORDED_AT = Instant.parse("2026-01-01T00:00:00Z");

    @Test
    void openingSalaryKeepsNullPreviousPayAndHasNoDelta() {
        var change = new SalaryChange(1, null, AnnualSalary.parse("0.01", "GBP"),
                "Starting salary", "hr1", RECORDED_AT);

        assertThat(change.previousSalary()).isNull();
        assertThat(change.newSalary().amount()).isEqualTo("0.01");
        assertThat(change.delta()).isEqualTo(new SalaryChange.Delta(null, null, ChangeType.INITIAL));
    }

    @ParameterizedTest
    @CsvSource({
            "600000.00, 720000.00, 120000.00, 20.00, INCREASE",
            "800000.00, 720000.00, -80000.00, -10.00, DECREASE",
            "600000.00, 800000.00, 200000.00, 33.33, INCREASE",
            "900000.00, 850000.00, -50000.00, -5.56, DECREASE",
            "200.00, 200.01, 0.01, 0.01, INCREASE",
            "200.00, 199.99, -0.01, -0.01, DECREASE",
            "1000.00, 1000.01, 0.01, 0.00, INCREASE",
            "1000.00, 999.99, -0.01, 0.00, DECREASE",
            "99999999999999.99, 99999999999999.98, -0.01, 0.00, DECREASE",
            "0.01, 99999999999999.99, 99999999999999.98, 999999999999999800.00, INCREASE"
    })
    void calculatesExactAmountAndRoundsPercentageOnce(
            String previous, String next, String amount, String percentage, ChangeType type) {
        var change = revision(AnnualSalary.parse(previous, "INR"), AnnualSalary.parse(next, "INR"));
        var delta = change.delta();

        assertThat(delta.amount()).isEqualByComparingTo(new BigDecimal(amount));
        assertThat(delta.percentage()).isEqualByComparingTo(new BigDecimal(percentage));
        assertThat(delta.amount().toPlainString()).isEqualTo(amount);
        assertThat(delta.percentage().toPlainString()).isEqualTo(percentage);
        assertThat(delta.type()).isEqualTo(type);
    }

    @Test
    void rejectsUnchangedPayAndMixedCurrencyAsInvalidRevisionData() {
        var salary = AnnualSalary.parse("10", "INR");
        assertThatIllegalArgumentException().isThrownBy(() -> revision(salary, AnnualSalary.parse("10.00", "INR")));
        assertThatIllegalArgumentException().isThrownBy(() -> revision(salary, AnnualSalary.parse("20.00", "USD")));
    }

    private static SalaryChange revision(AnnualSalary previous, AnnualSalary next) {
        return new SalaryChange(2, previous, next, "Annual review", "hr2", RECORDED_AT);
    }
}
