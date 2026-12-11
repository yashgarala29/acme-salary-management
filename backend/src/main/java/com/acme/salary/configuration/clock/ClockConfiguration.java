package com.acme.salary.configuration.clock;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Provides the application-wide UTC {@link Clock} bean for deterministic time-based operations.
 */
@Configuration(proxyBeanMethods = false)
public class ClockConfiguration {

    @Bean
    Clock utcClock() {
        return Clock.systemUTC();
    }
}
