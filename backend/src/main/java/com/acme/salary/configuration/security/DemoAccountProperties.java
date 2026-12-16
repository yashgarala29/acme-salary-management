package com.acme.salary.configuration.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Controls explicit provisioning of synthetic demonstration HR login accounts.
 *
 * @param enabled whether documented local demo accounts should be provisioned on startup
 */
@ConfigurationProperties(prefix = "acme.security.demo-accounts")
public record DemoAccountProperties(boolean enabled) {
}
