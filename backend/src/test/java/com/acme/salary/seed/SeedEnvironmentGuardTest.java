package com.acme.salary.seed;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SeedEnvironmentGuardTest {

    @Test
    void ignoresNonSeedStartup() {
        var env = new MockEnvironment()
                .withProperty("spring.datasource.url", "jdbc:sqlite:salary-management.db");
        env.setActiveProfiles("demo");

        assertThatCode(() -> SeedEnvironmentGuard.validate(env)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "jdbc:sqlite:salary-management-demo.db",
            "jdbc:sqlite:/tmp/acme/salary-management-demo.db",
            "jdbc:sqlite:./target/demo-employees.db",
            "jdbc:sqlite:C:\\temp\\acme\\salary-management-demo.db"
    })
    void acceptsExplicitDemoSeedConfigurationAcrossPlatforms(String url) {
        var env = validDemoSeedEnv(url);
        assertThatCode(() -> SeedEnvironmentGuard.validate(env)).doesNotThrowAnyException();
    }

    @Test
    void requiresDemoProfileAndSeedEnabledFlag() {
        var missingDemo = new MockEnvironment()
                .withProperty("acme.seed.enabled", "true")
                .withProperty("spring.datasource.url", "jdbc:sqlite:salary-management-demo.db");
        missingDemo.setActiveProfiles("seed");

        assertThatThrownBy(() -> SeedEnvironmentGuard.validate(missingDemo))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("'demo'");

        var disabledFlag = validDemoSeedEnv("jdbc:sqlite:salary-management-demo.db")
                .withProperty("acme.seed.enabled", "false");
        assertThatThrownBy(() -> SeedEnvironmentGuard.validate(disabledFlag))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("acme.seed.enabled=true");
    }

    @ParameterizedTest
    @ValueSource(strings = {"prod", "production", "staging", "live"})
    void rejectsConflictingProductionProfiles(String forbidden) {
        var env = validDemoSeedEnv("jdbc:sqlite:salary-management-demo.db");
        env.setActiveProfiles("demo", "seed", forbidden);

        assertThatThrownBy(() -> SeedEnvironmentGuard.validate(env))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(forbidden);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "jdbc:sqlite:salary-management.db",
            "jdbc:sqlite:/data/prod-demo.db",
            "jdbc:sqlite:/data/production-demo.db",
            "jdbc:sqlite:/data/employees.db",
            "jdbc:sqlite:C:\\data\\prod-demo.db",
            "jdbc:sqlite:C:\\data\\employees.db",
            "jdbc:sqlite::memory:",
            "jdbc:postgresql://localhost/demo"
    })
    void rejectsNonDemoOrProductionDatabaseTargets(String url) {
        var env = validDemoSeedEnv(url);

        assertThatThrownBy(() -> SeedEnvironmentGuard.validate(env))
                .isInstanceOf(IllegalStateException.class);
    }

    private static MockEnvironment validDemoSeedEnv(String datasourceUrl) {
        var env = new MockEnvironment()
                .withProperty("acme.seed.enabled", "true")
                .withProperty("spring.datasource.url", datasourceUrl);
        env.setActiveProfiles("demo", "seed");
        return env;
    }
}
