package com.acme.salary.authentication.persistence;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

import com.acme.salary.configuration.security.DemoAccountProperties;
import com.acme.salary.configuration.security.ReviewerAccountProperties;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Isolates demonstration HR accounts to explicit demo configurations and provisions
 * optional externalized reviewer credentials without overwriting manually managed passwords.
 */
@Slf4j
@Component
public class AppUserProvisioner {

    private static final Set<String> NON_DEMO_PROFILES = Set.of("prod", "production", "staging", "live");
    private static final Pattern BCRYPT_HASH_PATTERN =
            Pattern.compile("^\\$2[aby]\\$(0[4-9]|[12][0-9]|3[01])\\$[./A-Za-z0-9]{53}$");

    private static final List<AccountSeed> LEGACY_DEMO_ACCOUNTS = List.of(
            new AccountSeed("hr1", "$2b$12$D3D3dpwrbQUoAWyNsKgV7u0blREMziicHZsFquKb/p1wjj3c0mDbm"),
            new AccountSeed("hr2", "$2b$12$z6RNvLc9nK5hOIn4nV0yuOq/jc28RiJoj2oWoOi5AMHNRpolRgC86"),
            new AccountSeed("hr3", "$2b$12$Plc8OfxrGGxk8rZd3J/7FOE5TQFuUzTXW9Hghmfujv8dNzl6Mgsyy"));

    private final Environment environment;
    private final DemoAccountProperties demoAccounts;
    private final ReviewerAccountProperties reviewer;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;

    public AppUserProvisioner(
            Environment environment,
            DemoAccountProperties demoAccounts,
            ReviewerAccountProperties reviewer,
            JdbcTemplate jdbc,
            PlatformTransactionManager transactionManager) {
        this.environment = Objects.requireNonNull(environment);
        this.demoAccounts = Objects.requireNonNull(demoAccounts);
        this.reviewer = Objects.requireNonNull(reviewer);
        this.jdbc = Objects.requireNonNull(jdbc);
        this.transactions = new TransactionTemplate(Objects.requireNonNull(transactionManager));
    }

    @PostConstruct
    public void provision() {
        ValidatedReviewer validatedReviewer = validateConfiguration();
        transactions.executeWithoutResult(status -> applyProvisioning(validatedReviewer));
    }

    ValidatedReviewer validateConfiguration() {
        if (demoAccounts.enabled()) {
            for (String profile : environment.getActiveProfiles()) {
                if (NON_DEMO_PROFILES.contains(profile.toLowerCase(Locale.ROOT))) {
                    throw new IllegalStateException(
                            "Demo account provisioning cannot run when profile '" + profile + "' is active");
                }
            }
        }

        boolean hasUsername = hasText(reviewer.username());
        boolean hasPasswordHash = hasText(reviewer.passwordHash());
        if (!hasUsername && !hasPasswordHash) {
            return null;
        }
        if (hasUsername != hasPasswordHash) {
            throw new IllegalStateException(
                    "Reviewer provisioning requires both acme.security.reviewer.username "
                            + "and acme.security.reviewer.password-hash");
        }

        String normalizedUsername = reviewer.username().trim();
        if (!UsernamePolicy.isValid(normalizedUsername)) {
            throw new IllegalStateException(
                    "Reviewer username must be 1 to 64 characters using letters, digits, '.', '_', or '-'");
        }

        String passwordHash = reviewer.passwordHash();
        if (!BCRYPT_HASH_PATTERN.matcher(passwordHash).matches()) {
            throw new IllegalStateException(
                    "Reviewer passwordHash must be a valid 60-character BCrypt hash");
        }
        return new ValidatedReviewer(normalizedUsername, passwordHash);
    }

    private void applyProvisioning(ValidatedReviewer validatedReviewer) {
        if (demoAccounts.enabled()) {
            for (AccountSeed demo : LEGACY_DEMO_ACCOUNTS) {
                jdbc.update(
                        "INSERT INTO app_user (username, password_hash) VALUES (?, ?) ON CONFLICT (username) DO NOTHING",
                        demo.username(),
                        demo.passwordHash());
            }
            log.info("Ensured {} demo HR accounts are present under explicit demo configuration",
                    LEGACY_DEMO_ACCOUNTS.size());
        } else {
            int retired = 0;
            for (AccountSeed demo : LEGACY_DEMO_ACCOUNTS) {
                retired += jdbc.update(
                        "DELETE FROM app_user WHERE username = ? AND password_hash = ?",
                        demo.username(),
                        demo.passwordHash());
            }
            if (retired > 0) {
                log.info("Retired {} unrotated legacy demo HR account(s) in non-demo configuration", retired);
            }
        }

        if (validatedReviewer != null) {
            int inserted = jdbc.update(
                    "INSERT INTO app_user (username, password_hash) VALUES (?, ?) ON CONFLICT (username) DO NOTHING",
                    validatedReviewer.username(),
                    validatedReviewer.passwordHash());
            if (inserted > 0) {
                log.info("Provisioned configured reviewer account username={}", validatedReviewer.username());
            } else {
                log.info("Preserved existing credentials for configured reviewer username={}",
                        validatedReviewer.username());
            }
        }
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private record AccountSeed(String username, String passwordHash) {
    }

    record ValidatedReviewer(String username, String passwordHash) {
    }
}
