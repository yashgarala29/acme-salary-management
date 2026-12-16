package com.acme.salary.seed;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * CLI entry point that executes the demonstration employee seed only under explicit {@code demo,seed} activation.
 */
@Slf4j
@Component
@Profile("seed")
@ConditionalOnProperty(name = "acme.seed.enabled", havingValue = "true")
public class DemoSeedRunner implements ApplicationRunner {

    private final Environment environment;
    private final DemoEmployeeSeeder seeder;

    public DemoSeedRunner(Environment environment, DemoEmployeeSeeder seeder) {
        this.environment = environment;
        this.seeder = seeder;
    }

    @Override
    public void run(ApplicationArguments args) {
        SeedEnvironmentGuard.validate(environment);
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
