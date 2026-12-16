package com.acme.salary.seed;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;

import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

/**
 * Validates seed execution safeguards before HikariCP or Flyway opens any SQLite file.
 */
public class SeedEnvironmentGuard implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    private static final String SQLITE_PREFIX = "jdbc:sqlite:";
    private static final Set<String> FORBIDDEN_PROFILES = Set.of("prod", "production", "staging", "live");
    private static final String DEFAULT_DATABASE = "salary-management.db";

    @Override
    public void initialize(ConfigurableApplicationContext applicationContext) {
        validate(applicationContext.getEnvironment());
    }

    public static void validate(Environment environment) {
        if (!environment.acceptsProfiles(Profiles.of("seed"))) {
            return;
        }
        if (!environment.acceptsProfiles(Profiles.of("demo"))) {
            throw new IllegalStateException("Demo seeding requires the 'demo' profile alongside 'seed'");
        }
        for (String profile : environment.getActiveProfiles()) {
            if (FORBIDDEN_PROFILES.contains(profile.toLowerCase(Locale.ROOT))) {
                throw new IllegalStateException("Demo seeding cannot run with profile '" + profile + "'");
            }
        }
        boolean seedEnabled = Boolean.TRUE.equals(environment.getProperty("acme.seed.enabled", Boolean.class));
        if (!seedEnabled) {
            throw new IllegalStateException("Demo seeding requires acme.seed.enabled=true");
        }
        validateDatasourceUrl(environment.getProperty("spring.datasource.url"));
    }

    static void validateDatasourceUrl(String datasourceUrl) {
        if (datasourceUrl == null || !datasourceUrl.startsWith(SQLITE_PREFIX)) {
            throw new IllegalStateException("Demo seeding requires a file-backed SQLite datasource URL");
        }
        String target = datasourceUrl.substring(SQLITE_PREFIX.length()).strip();
        int queryIndex = target.indexOf('?');
        if (queryIndex >= 0) {
            target = target.substring(0, queryIndex);
        }
        if (target.isEmpty() || target.startsWith(":memory:") || target.startsWith("file::memory:")) {
            throw new IllegalStateException("Demo seeding requires a persistent demo SQLite file");
        }
        String normalizedSlashes = target.replace('\\', '/');
        int lastSlash = normalizedSlashes.lastIndexOf('/');
        String fileName = (lastSlash >= 0 ? normalizedSlashes.substring(lastSlash + 1) : normalizedSlashes)
                .toLowerCase(Locale.ROOT);
        String normalizedTarget = normalizedSlashes.toLowerCase(Locale.ROOT);
        if (fileName.equals(DEFAULT_DATABASE)
                || normalizedTarget.contains("prod")
                || normalizedTarget.contains("production")
                || normalizedTarget.contains("staging")
                || normalizedTarget.contains("live")
                || !fileName.contains("demo")) {
            throw new IllegalStateException(
                    "Refusing to seed non-demo database target '" + fileName + "'; use a dedicated demo SQLite file");
        }
    }
}
