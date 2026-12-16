package com.acme.salary.authentication.persistence;

import com.acme.salary.configuration.security.DemoAccountProperties;
import com.acme.salary.configuration.security.ReviewerAccountProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class AppUserProvisionerTest {

    private static final String VALID_HASH = new BCryptPasswordEncoder(4).encode("StrongReviewerPass!1");

    @Test
    void usernamePolicyMatchesAppUserConstraints() {
        assertThat(UsernamePolicy.isValid("hr1")).isTrue();
        assertThat(UsernamePolicy.isValid("reviewer.lead_1-eu")).isTrue();
        assertThat(UsernamePolicy.isValid("a".repeat(UsernamePolicy.MAX_LENGTH))).isTrue();

        assertThat(UsernamePolicy.isValid(null)).isFalse();
        assertThat(UsernamePolicy.isValid("")).isFalse();
        assertThat(UsernamePolicy.isValid("hr 1")).isFalse();
        assertThat(UsernamePolicy.isValid("hr@acme")).isFalse();
        assertThat(UsernamePolicy.isValid("a".repeat(UsernamePolicy.MAX_LENGTH + 1))).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"prod", "production", "staging", "live"})
    void rejectsDemoAccountsWhenNonDemoProfileIsActive(String profile) {
        var env = new MockEnvironment();
        env.setActiveProfiles(profile);

        var provisioner = provisioner(env, true, new ReviewerAccountProperties(null, null));

        assertThatThrownBy(provisioner::validateConfiguration)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(profile);
    }

    @Test
    void allowsMissingReviewerConfigurationWhenDemoAccountsDisabled() {
        var provisioner = provisioner(new MockEnvironment(), false, new ReviewerAccountProperties(null, "  "));

        assertThat(provisioner.validateConfiguration()).isNull();
    }

    @Test
    void rejectsIncompleteReviewerConfiguration() {
        var missingHash = provisioner(new MockEnvironment(), false, new ReviewerAccountProperties("reviewer", " "));
        assertThatThrownBy(missingHash::validateConfiguration)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("both");

        var missingUser = provisioner(new MockEnvironment(), false, new ReviewerAccountProperties(" ", VALID_HASH));
        assertThatThrownBy(missingUser::validateConfiguration)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("both")
                .hasMessageNotContaining(VALID_HASH);
    }

    @ParameterizedTest
    @ValueSource(strings = {"bad user", "user@acme.com", "too_long_username_exceeding_sixty_four_characters_limit_123456789"})
    void rejectsInvalidReviewerUsername(String badUsername) {
        var provisioner = provisioner(new MockEnvironment(), false, new ReviewerAccountProperties(badUsername, VALID_HASH));

        assertThatThrownBy(provisioner::validateConfiguration)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("1 to 64")
                .hasMessageNotContaining(VALID_HASH);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "plaintext-secret",
            "$2b$03$D3D3dpwrbQUoAWyNsKgV7u0blREMziicHZsFquKb/p1wjj3c0mDbm",
            "$2b$12$short",
            " $2b$12$D3D3dpwrbQUoAWyNsKgV7u0blREMziicHZsFquKb/p1wjj3c0mDbm",
            "$2b$12$D3D3dpwrbQUoAWyNsKgV7u0blREMziicHZsFquKb/p1wjj3c0mDbm "
    })
    void rejectsInvalidReviewerPasswordHashWithoutLeakingValue(String badHash) {
        var provisioner = provisioner(new MockEnvironment(), false, new ReviewerAccountProperties("reviewer", badHash));

        assertThatThrownBy(provisioner::validateConfiguration)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("BCrypt")
                .hasMessageNotContaining(badHash.strip());
    }

    @Test
    void acceptsAndTrimsValidReviewerCredentials() {
        var provisioner = provisioner(
                new MockEnvironment(),
                false,
                new ReviewerAccountProperties("  reviewer.1  ", VALID_HASH));

        AppUserProvisioner.ValidatedReviewer validated = provisioner.validateConfiguration();
        assertThat(validated).isEqualTo(new AppUserProvisioner.ValidatedReviewer("reviewer.1", VALID_HASH));
    }

    private static AppUserProvisioner provisioner(
            MockEnvironment env,
            boolean demoEnabled,
            ReviewerAccountProperties reviewer) {
        return new AppUserProvisioner(
                env,
                new DemoAccountProperties(demoEnabled),
                reviewer,
                mock(JdbcTemplate.class),
                mock(PlatformTransactionManager.class));
    }
}
