package com.acme.salary.authentication.application;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.Set;

import com.acme.salary.authentication.persistence.UsernamePolicy;
import com.acme.salary.configuration.security.JwtProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.AccountStatusException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.ProviderNotFoundException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

/**
 * Application service orchestrating HR authentication and token revocation.
 */
@Slf4j
@Service
public class AuthenticationService {

    /**
     * BCrypt password encoders process up to 72 UTF-8 bytes without truncation.
     */
    public static final int MAX_PASSWORD_BYTES = 72;

    private final AuthenticationManager authenticationManager;
    private final AccessTokenIssuer accessTokenIssuer;
    private final TokenRevocationStore tokenRevocationStore;
    private final JwtProperties jwtProperties;
    private final LoginAttemptLimiter loginAttemptLimiter;

    @Autowired
    public AuthenticationService(
            AuthenticationManager authenticationManager,
            AccessTokenIssuer accessTokenIssuer,
            TokenRevocationStore tokenRevocationStore,
            JwtProperties jwtProperties,
            LoginAttemptLimiter loginAttemptLimiter) {
        this.authenticationManager = Objects.requireNonNull(authenticationManager);
        this.accessTokenIssuer = Objects.requireNonNull(accessTokenIssuer);
        this.tokenRevocationStore = Objects.requireNonNull(tokenRevocationStore);
        this.jwtProperties = Objects.requireNonNull(jwtProperties);
        this.loginAttemptLimiter = Objects.requireNonNull(loginAttemptLimiter);
    }

    /**
     * Authenticates an HR user from a resolved client address and issues a scoped bearer token.
     */
    public IssuedToken login(String username, String password, String clientAddress) {
        String normalizedUsername = validateCredentials(username, password);
        loginAttemptLimiter.ensureAllowed(clientAddress, normalizedUsername);

        String authenticatedActor;
        try {
            authenticatedActor = authenticationManager
                    .authenticate(UsernamePasswordAuthenticationToken.unauthenticated(normalizedUsername, password))
                    .getName();
        } catch (BadCredentialsException | UsernameNotFoundException | AccountStatusException ex) {
            loginAttemptLimiter.recordFailure(clientAddress, normalizedUsername);
            log.warn("HR login rejected: invalid credentials");
            throw new InvalidCredentialsException();
        } catch (AuthenticationServiceException | ProviderNotFoundException ex) {
            throw new AuthenticationInfrastructureException(ex);
        } catch (AuthenticationException ex) {
            loginAttemptLimiter.recordFailure(clientAddress, normalizedUsername);
            log.warn("HR login rejected: authentication failure ({})", ex.getClass().getSimpleName());
            throw new InvalidCredentialsException();
        }

        loginAttemptLimiter.recordSuccess(clientAddress, normalizedUsername);
        IssuedToken token = accessTokenIssuer.issue(authenticatedActor, Set.of(jwtProperties.requiredScope()));
        log.info("HR login succeeded for actor={}", authenticatedActor);
        return token;
    }

    /**
     * Authenticates an HR user without remote client context (defaults client key to {@code local}).
     */
    public IssuedToken login(String username, String password) {
        return login(username, password, "local");
    }

    /**
     * Revokes the current access token so subsequent requests using it are rejected.
     */
    public void logout(String actor, String tokenId, Instant expiresAt) {
        tokenRevocationStore.revoke(tokenId, expiresAt);
        log.info("HR logout succeeded for actor={}", actor != null ? actor : "unknown");
    }

    private static String validateCredentials(String username, String password) {
        var errors = new LinkedHashMap<String, String>();
        String normalizedUsername = null;
        if (username == null || username.isBlank()) {
            errors.put("username", "Username is required");
        } else {
            normalizedUsername = username.trim();
            if (normalizedUsername.length() > UsernamePolicy.MAX_LENGTH) {
                errors.put("username", "Username must be at most " + UsernamePolicy.MAX_LENGTH + " characters");
            } else if (!UsernamePolicy.isValid(normalizedUsername)) {
                errors.put("username", "Username may only contain letters, digits, dots, underscores, and hyphens");
            }
        }

        if (password == null || password.isEmpty()) {
            errors.put("password", "Password is required");
        } else if (password.indexOf('\0') >= 0) {
            errors.put("password", "Password contains unsupported characters");
        } else if (password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            errors.put("password", "Password must be at most " + MAX_PASSWORD_BYTES + " UTF-8 bytes");
        }

        if (!errors.isEmpty()) {
            log.warn("HR login rejected: validation failed fields={}", errors.keySet());
            throw new LoginValidationException(errors);
        }
        return normalizedUsername;
    }
}
