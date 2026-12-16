package com.acme.salary.seed;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DemoSeedRunnerTest {

    @Mock
    private DemoEmployeeSeeder seeder;

    @Test
    void enablesStartupAutoSeedByDefaultAndDemoWhenConfigured() {
        var defaultEnv = new MockEnvironment()
                .withProperty("acme.seed.on-startup", "true");
        assertThat(DemoSeedRunner.shouldAutoSeedOnStartup(defaultEnv)).isTrue();

        var demoEnv = new MockEnvironment()
                .withProperty("acme.seed.on-startup", "true");
        demoEnv.setActiveProfiles("demo");
        assertThat(DemoSeedRunner.shouldAutoSeedOnStartup(demoEnv)).isTrue();
    }

    @Test
    void disablesStartupAutoSeedWhenPropertyIsFalseOrMissing() {
        var disabledEnv = new MockEnvironment()
                .withProperty("acme.seed.on-startup", "false");
        assertThat(DemoSeedRunner.shouldAutoSeedOnStartup(disabledEnv)).isFalse();

        var unsetEnv = new MockEnvironment();
        assertThat(DemoSeedRunner.shouldAutoSeedOnStartup(unsetEnv)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"prod", "production", "staging", "live"})
    void disablesStartupAutoSeedWhenNonDemoProfileIsActive(String profile) {
        var env = new MockEnvironment()
                .withProperty("acme.seed.on-startup", "true");
        env.setActiveProfiles(profile);

        assertThat(DemoSeedRunner.shouldAutoSeedOnStartup(env)).isFalse();
    }

    @Test
    void runExecutesStartupSeedWhenEnabledAndNonProduction() {
        var env = new MockEnvironment()
                .withProperty("acme.seed.on-startup", "true");
        when(seeder.seed()).thenReturn(sampleResult());

        new DemoSeedRunner(env, seeder).run(new DefaultApplicationArguments());

        verify(seeder, times(1)).seed();
    }

    @Test
    void runSkipsStartupSeedWhenDisabled() {
        var env = new MockEnvironment()
                .withProperty("acme.seed.on-startup", "false");

        new DemoSeedRunner(env, seeder).run(new DefaultApplicationArguments());

        verify(seeder, never()).seed();
    }

    @Test
    void runValidatesEnvironmentAndExecutesOnceWhenSeedProfileIsActive() {
        var validSeedEnv = new MockEnvironment()
                .withProperty("acme.seed.enabled", "true")
                .withProperty("acme.seed.on-startup", "true")
                .withProperty("spring.datasource.url", "jdbc:sqlite:salary-management-demo.db");
        validSeedEnv.setActiveProfiles("demo", "seed");
        when(seeder.seed()).thenReturn(sampleResult());

        new DemoSeedRunner(validSeedEnv, seeder).run(new DefaultApplicationArguments());

        verify(seeder, times(1)).seed();

        var invalidSeedEnv = new MockEnvironment()
                .withProperty("acme.seed.enabled", "true")
                .withProperty("spring.datasource.url", "jdbc:sqlite:salary-management.db");
        invalidSeedEnv.setActiveProfiles("demo", "seed");

        assertThatThrownBy(() -> new DemoSeedRunner(invalidSeedEnv, seeder).run(new DefaultApplicationArguments()))
                .isInstanceOf(IllegalStateException.class);
    }

    private static DemoSeedResult sampleResult() {
        return new DemoSeedResult(
                10_000,
                10_000,
                0,
                10_000,
                10_000,
                Duration.ofMillis(150),
                Map.of("IN", 5000, "US", 3000, "GB", 2000),
                Map.of("ENG", 5000, "OPS", 3000, "SALES", 2000));
    }
}
