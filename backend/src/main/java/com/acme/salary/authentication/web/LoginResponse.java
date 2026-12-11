package com.acme.salary.authentication.web;

import com.acme.salary.authentication.application.IssuedToken;

/**
 * Response payload for {@code POST /api/v1/auth/login}.
 */
public record LoginResponse(String accessToken, String tokenType, long expiresIn) {

    public static LoginResponse from(IssuedToken token) {
        return new LoginResponse(token.accessToken(), token.tokenType(), token.expiresInSeconds());
    }
}
