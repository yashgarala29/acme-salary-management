package com.acme.salary.authentication;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import static com.acme.salary.configuration.SecurityConfiguration.JWT_ISSUER;

@Slf4j
@RestController
class LoginController {

    private static final Duration TOKEN_LIFETIME = Duration.ofMinutes(15);

    private final AuthenticationManager authenticationManager;
    private final JwtEncoder jwtEncoder;
    private final Clock clock;

    LoginController(AuthenticationManager authenticationManager, JwtEncoder jwtEncoder, Clock clock) {
        this.authenticationManager = authenticationManager;
        this.jwtEncoder = jwtEncoder;
        this.clock = clock;
    }

    @PostMapping("/api/v1/auth/login")
    ResponseEntity<LoginResponse> login(@RequestBody LoginRequest request) {
        if (request.username() == null || request.username().isBlank()
                || request.password() == null || request.password().isEmpty()) {
            log.warn("HR login rejected: missing username or password");
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Username and password are required");
        }

        String username;
        try {
            username = authenticationManager.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(
                    request.username(), request.password())).getName();
        } catch (BadCredentialsException invalidCredentials) {
            log.warn("HR login rejected: invalid credentials");
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid username or password");
        }

        Instant issuedAt = clock.instant();
        var claims = JwtClaimsSet.builder()
                .issuer(JWT_ISSUER)
                .id(java.util.UUID.randomUUID().toString())
                .subject(username)
                .issuedAt(issuedAt)
                .expiresAt(issuedAt.plus(TOKEN_LIFETIME))
                .claim("scope", "hr")
                .build();
        var header = JwsHeader.with(MacAlgorithm.HS256).build();
        String token = jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        log.info("HR login succeeded for actor={}", username);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new LoginResponse(token, "Bearer", TOKEN_LIFETIME.toSeconds()));
    }

    record LoginRequest(String username, String password) {}

    record LoginResponse(String accessToken, String tokenType, long expiresIn) {}
}
