package com.acme.salary.employee.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class AnnualSalaryTest {

    @ParameterizedTest
    @CsvSource({
            "600000, INR, 60000000, 600000.00",
            "1250.75, USD, 125075, 1250.75",
            "100.1, GBP, 10010, 100.10",
            "0.01, GBP, 1, 0.01",
            "99999999999999.99, INR, 9999999999999999, 99999999999999.99"
    })
    void convertsExactlyInBothDirections(String input, String currency, long minorUnits, String formatted) {
        var salary = AnnualSalary.parse(input, currency);

        assertThat(salary.minorUnits()).isEqualTo(minorUnits);
        assertThat(salary.amount()).isEqualTo(formatted);
        assertThat(AnnualSalary.fromMinorUnits(minorUnits, currency)).isEqualTo(salary);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ", "0", "0.00", "-1", "1.001", "1e2", "1E+2", "1,500", "2x", "12.",
            "+12", " 12.00", "100000000000000", "92233720368547758.08"
    })
    void rejectsInvalidAmounts(String amount) {
        assertThatIllegalArgumentException().isThrownBy(() -> AnnualSalary.parse(amount, "INR"));
    }

    @Test
    void rejectsUnsupportedCurrencyAndOutOfRangeStoredAmounts() {
        assertThatIllegalArgumentException().isThrownBy(() -> AnnualSalary.parse("1.00", "EUR"));
        assertThatIllegalArgumentException().isThrownBy(() -> AnnualSalary.fromMinorUnits(0, "USD"));
        assertThatIllegalArgumentException().isThrownBy(() -> AnnualSalary.fromMinorUnits(Long.MAX_VALUE, "USD"));
    }
}
