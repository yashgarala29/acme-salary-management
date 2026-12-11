package com.acme.salary.authentication.security;

import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;

import com.acme.salary.authentication.application.IssuedToken;
import com.acme.salary.configuration.security.JwtProperties;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import static org.assertj.core.api.Assertions.assertThat;

class NimbusJwtAccessTokenIssuerTest {

    @Test
    void issuesSignedJwtWithConfiguredClaimsAndLifetime() throws Exception {
        var generator = KeyGenerator.getInstance("HmacSHA256");
        generator.init(256);
        SecretKey key = generator.generateKey();

        var properties = new JwtProperties("acme-salary-test", Duration.ofMinutes(10), "hr");
        Instant now = Instant.parse("2026-01-01T10:00:00Z");
        var issuer = new NimbusJwtAccessTokenIssuer(
                new NimbusJwtEncoder(new ImmutableSecret<>(key)),
                properties,
                Clock.fixed(now, ZoneOffset.UTC));

        IssuedToken issued = issuer.issue("hr1", Set.of("hr"));

        assertThat(issued.tokenType()).isEqualTo("Bearer");
        assertThat(issued.expiresInSeconds()).isEqualTo(600);

        var decoder = NimbusJwtDecoder.withSecretKey(key).build();
        var timestampValidator = new JwtTimestampValidator();
        timestampValidator.setClock(Clock.fixed(now, ZoneOffset.UTC));
        decoder.setJwtValidator(timestampValidator);

        Jwt decoded = decoder.decode(issued.accessToken());
        assertThat(decoded.getClaimAsString("iss")).isEqualTo("acme-salary-test");
        assertThat(decoded.getSubject()).isEqualTo("hr1");
        assertThat(decoded.getId()).isNotBlank();
        assertThat(decoded.getIssuedAt()).isEqualTo(now);
        assertThat(decoded.getExpiresAt()).isEqualTo(now.plus(Duration.ofMinutes(10)));
        assertThat(decoded.getClaimAsString("scope")).isEqualTo("hr");
    }
}
