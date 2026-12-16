package com.acme.salary.configuration.security;

import java.time.Duration;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtPropertiesTest {

    @Test
    void normalizesBlankDefaultsAndSurroundingWhitespace() {
        var defaulted = new JwtProperties("  ", Duration.ZERO, "   ");
        assertThat(defaulted.issuer()).isEqualTo("acme-salary");
        assertThat(defaulted.tokenLifetime()).isEqualTo(Duration.ofMinutes(15));
        assertThat(defaulted.requiredScope()).isEqualTo("hr");

        var trimmed = new JwtProperties("  acme-custom  ", Duration.ofMinutes(5), "  hr-audit \t ");
        assertThat(trimmed.issuer()).isEqualTo("acme-custom");
        assertThat(trimmed.tokenLifetime()).isEqualTo(Duration.ofMinutes(5));
        assertThat(trimmed.requiredScope()).isEqualTo("hr-audit");
    }

    @Test
    void rejectsRequiredScopeWithInternalWhitespace() {
        assertThatThrownBy(() -> new JwtProperties("acme-salary", Duration.ofMinutes(15), "hr admin"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("required-scope");
    }
}
