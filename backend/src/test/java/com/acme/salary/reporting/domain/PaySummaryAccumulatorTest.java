package com.acme.salary.reporting.domain;

import java.math.BigInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class PaySummaryAccumulatorTest {

    @ParameterizedTest
    @CsvSource({
            "1, 0.01",
            "1000, 10.00",
            "9999999999999999, 99999999999999.99"
    })
    void oneEmployeeHasIdenticalTotalMinimumAverageAndMaximum(long minorUnits, String amount) {
        var accumulator = new PaySummaryAccumulator();
        accumulator.add("INR", minorUnits);

        assertThat(accumulator.summaries()).singleElement().satisfies(group -> {
            assertThat(group.currency()).isEqualTo("INR");
            assertThat(group.employeeCount()).isEqualTo(1);
            assertThat(group.totalAnnualPay().toPlainString()).isEqualTo(amount);
            assertThat(group.minAnnualPay().toPlainString()).isEqualTo(amount);
            assertThat(group.averageAnnualPay().toPlainString()).isEqualTo(amount);
            assertThat(group.maxAnnualPay().toPlainString()).isEqualTo(amount);
        });
    }

    @ParameterizedTest
    @CsvSource({
            "1000, 1001, 20.01, 10.01, 10.00, 10.01",
            "1001, 1001, 20.02, 10.01, 10.01, 10.01",
            "60000000, 90000000, 1500000.00, 750000.00, 600000.00, 900000.00",
            "1, 2, 0.03, 0.02, 0.01, 0.02"
    })
    void calculatesExactStatisticsAndRoundsAverageHalfUpOnce(
            long first, long second, String total, String average, String minimum, String maximum) {
        var accumulator = new PaySummaryAccumulator();
        accumulator.add("GBP", second);
        accumulator.add("GBP", first);

        var result = accumulator.summaries().get(0);
        assertThat(result.employeeCount()).isEqualTo(2);
        assertThat(result.totalAnnualPay().toPlainString()).isEqualTo(total);
        assertThat(result.averageAnnualPay().toPlainString()).isEqualTo(average);
        assertThat(result.minAnnualPay().toPlainString()).isEqualTo(minimum);
        assertThat(result.maxAnnualPay().toPlainString()).isEqualTo(maximum);
    }

    @Test
    void keepsCurrencyGroupsIndependentAndOrderedRegardlessOfInputOrder() {
        var accumulator = new PaySummaryAccumulator();
        accumulator.add("USD", 120_00);
        accumulator.add("INR", 600_00);
        accumulator.add("GBP", 80_00);
        accumulator.add("USD", 80_00);

        var groups = accumulator.summaries();
        assertThat(groups).extracting(PaySummary::currency).containsExactly("GBP", "INR", "USD");
        assertThat(groups).extracting(PaySummary::employeeCount).containsExactly(1L, 1L, 2L);
        assertThat(groups).extracting(group -> group.totalAnnualPay().toPlainString())
                .containsExactly("80.00", "600.00", "200.00");
        assertThat(groups.get(2).averageAnnualPay().toPlainString()).isEqualTo("100.00");
    }

    @Test
    void accumulatesOneThousandMaximumSalariesBeyondSignedLongRange() {
        var accumulator = new PaySummaryAccumulator();
        for (int employee = 0; employee < 1000; employee++) {
            accumulator.add("USD", 9_999_999_999_999_999L);
        }

        var result = accumulator.summaries().get(0);
        assertThat(result.employeeCount()).isEqualTo(1000);
        assertThat(result.totalAnnualPay().unscaledValue()).isGreaterThan(BigInteger.valueOf(Long.MAX_VALUE));
        assertThat(result.totalAnnualPay().toPlainString()).isEqualTo("99999999999999990.00");
        assertThat(result.averageAnnualPay().toPlainString()).isEqualTo("99999999999999.99");
        assertThat(result.minAnnualPay()).isEqualByComparingTo(result.maxAnnualPay());
    }

    @Test
    void emptyInputHasNoRepresentedCurrencies() {
        assertThat(new PaySummaryAccumulator().summaries()).isEmpty();
    }

    @Test
    void rejectsNonPositiveIndividualAmountsWithoutCreatingAGroup() {
        var accumulator = new PaySummaryAccumulator();
        assertThatIllegalArgumentException().isThrownBy(() -> accumulator.add("INR", 0));
        assertThatIllegalArgumentException().isThrownBy(() -> accumulator.add("INR", -1));
        assertThat(accumulator.summaries()).isEmpty();
    }
}
