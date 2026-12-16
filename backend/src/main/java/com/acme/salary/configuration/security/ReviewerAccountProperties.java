package com.acme.salary.configuration.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Externalized reviewer account provisioning configuration for non-demo deployments.
 *
 * @param username     optional reviewer login identifier matching {@code app_user} constraints
 * @param passwordHash optional 60-character BCrypt hash for the reviewer account
 */
@ConfigurationProperties(prefix = "acme.security.reviewer")
public record ReviewerAccountProperties(String username, String passwordHash) {
}
