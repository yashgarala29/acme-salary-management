package com.acme.salary.authentication.application;

import java.util.Objects;

/**
 * Immutable representation of an issued access token returned by {@link AccessTokenIssuer}.
 *
 * @param accessToken      encoded bearer token string
 * @param tokenType        token scheme (e.g. {@code Bearer})
 * @param expiresInSeconds token lifetime in seconds
 */
public record IssuedToken(String accessToken, String tokenType, long expiresInSeconds) {

    public IssuedToken {
        Objects.requireNonNull(accessToken, "accessToken must not be null");
        Objects.requireNonNull(tokenType, "tokenType must not be null");
    }
}
