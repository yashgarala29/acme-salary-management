package com.acme.salary.authentication.application;

import java.util.Set;

/**
 * Port for minting signed access tokens for an authenticated subject.
 */
public interface AccessTokenIssuer {

    /**
     * Issues a new access token bound to the given subject and authorization scopes.
     *
     * @param subject authenticated actor identifier
     * @param scopes  granted OAuth2/JWT scopes
     * @return newly issued token details
     */
    IssuedToken issue(String subject, Set<String> scopes);
}
