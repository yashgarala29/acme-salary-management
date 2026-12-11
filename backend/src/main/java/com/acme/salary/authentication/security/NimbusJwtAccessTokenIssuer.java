package com.acme.salary.authentication.security;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import com.acme.salary.authentication.application.AccessTokenIssuer;
import com.acme.salary.authentication.application.IssuedToken;
import com.acme.salary.configuration.security.JwtProperties;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

/**
 * Nimbus-backed {@link AccessTokenIssuer} minting HS256 JWT bearer tokens.
 */
@Component
public class NimbusJwtAccessTokenIssuer implements AccessTokenIssuer {

    private final JwtEncoder jwtEncoder;
    private final JwtProperties jwtProperties;
    private final Clock clock;

    public NimbusJwtAccessTokenIssuer(JwtEncoder jwtEncoder, JwtProperties jwtProperties, Clock clock) {
        this.jwtEncoder = Objects.requireNonNull(jwtEncoder);
        this.jwtProperties = Objects.requireNonNull(jwtProperties);
        this.clock = Objects.requireNonNull(clock);
    }

    @Override
    public IssuedToken issue(String subject, Set<String> scopes) {
        Objects.requireNonNull(subject, "subject must not be null");
        Objects.requireNonNull(scopes, "scopes must not be null");

        Instant issuedAt = clock.instant();
        Instant expiresAt = issuedAt.plus(jwtProperties.tokenLifetime());
        var claims = JwtClaimsSet.builder()
                .issuer(jwtProperties.issuer())
                .id(UUID.randomUUID().toString())
                .subject(subject)
                .issuedAt(issuedAt)
                .expiresAt(expiresAt)
                .claim("scope", String.join(" ", scopes))
                .build();
        var header = JwsHeader.with(MacAlgorithm.HS256).build();
        String encoded = jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new IssuedToken(encoded, "Bearer", jwtProperties.tokenLifetime().toSeconds());
    }
}
