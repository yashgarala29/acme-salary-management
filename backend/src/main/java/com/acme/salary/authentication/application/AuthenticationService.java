package com.acme.salary.authentication.application;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.Set;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.stereotype.Service;

/**
 * Application service orchestrating HR authentication and token revocation.
 */
@Slf4j
@Service
public class AuthenticationService {

    private final AuthenticationManager authenticationManager;
    private final AccessTokenIssuer accessTokenIssuer;
    private final TokenRevocationStore tokenRevocationStore;
    private final String requiredScope;

    public AuthenticationService(
            AuthenticationManager authenticationManager,
            AccessTokenIssuer accessTokenIssuer,
            TokenRevocationStore tokenRevocationStore,
            @Value("${acme.security.jwt.required-scope:hr}") String requiredScope) {
        this.authenticationManager = Objects.requireNonNull(authenticationManager);
        this.accessTokenIssuer = Objects.requireNonNull(accessTokenIssuer);
        this.tokenRevocationStore = Objects.requireNonNull(tokenRevocationStore);
        this.requiredScope = Objects.requireNonNull(requiredScope);
    }

    /**
     * Authenticates an HR user and issues a scoped bearer token.
     */
    public IssuedToken login(String username, String password) {
        validateCredentials(username, password);

        String authenticatedActor;
        try {
            authenticatedActor = authenticationManager
                    .authenticate(UsernamePasswordAuthenticationToken.unauthenticated(username.trim(), password))
                    .getName();
        } catch (AuthenticationException ex) {
            log.warn("HR login rejected: invalid credentials");
            throw new InvalidCredentialsException();
        }

        IssuedToken token = accessTokenIssuer.issue(authenticatedActor, Set.of(requiredScope));
        log.info("HR login succeeded for actor={}", authenticatedActor);
        return token;
    }

    /**
     * Revokes the current access token so subsequent requests using it are rejected.
     */
    public void logout(String actor, String tokenId, Instant expiresAt) {
        tokenRevocationStore.revoke(tokenId, expiresAt);
        log.info("HR logout succeeded for actor={}", actor != null ? actor : "unknown");
    }

    private static void validateCredentials(String username, String password) {
        var errors = new LinkedHashMap<String, String>();
        if (username == null || username.isBlank()) {
            errors.put("username", "Username is required");
        }
        if (password == null || password.isEmpty()) {
            errors.put("password", "Password is required");
        }
        if (!errors.isEmpty()) {
            log.warn("HR login rejected: missing credentials");
            throw new MissingCredentialsException(errors);
        }
    }
}
