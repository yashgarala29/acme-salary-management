package com.acme.salary.seed;

import java.util.Locale;
import java.util.Set;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

/**
 * Seeds the 10,000 demonstration employees on application startup (and in explicit {@code demo,seed} CLI mode).
 */
@Slf4j
@Component
public class DemoSeedRunner implements ApplicationRunner {

    private static final Set<String> NON_DEMO_PROFILES = Set.of("prod", "production", "staging", "live");

    private final Environment environment;
    private final DemoEmployeeSeeder seeder;

    public DemoSeedRunner(Environment environment, DemoEmployeeSeeder seeder) {
        this.environment = environment;
        this.seeder = seeder;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (environment.acceptsProfiles(Profiles.of("seed"))) {
            SeedEnvironmentGuard.validate(environment);
            executeSeed();
            return;
        }
        if (shouldAutoSeedOnStartup(environment)) {
            executeSeed();
        }
    }

    static boolean shouldAutoSeedOnStartup(Environment environment) {
        if (!Boolean.TRUE.equals(environment.getProperty("acme.seed.on-startup", Boolean.class))) {
            return false;
        }
        for (String profile : environment.getActiveProfiles()) {
            if (NON_DEMO_PROFILES.contains(profile.toLowerCase(Locale.ROOT))) {
                return false;
            }
        }
        return true;
    }

    private void executeSeed() {
        DemoSeedResult result = seeder.seed();
        System.out.print(result.formatSummary());
        log.info("ACME demonstration seed completed: requested={}, inserted={}, skipped={}, openingHistory={}, total={}, durationMs={}",
                result.requestedEmployees(),
                result.insertedEmployees(),
                result.skippedEmployees(),
                result.openingHistoryInserted(),
                result.totalDemoEmployees(),
                result.executionTime().toMillis());
    }
}
