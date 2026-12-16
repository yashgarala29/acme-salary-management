package com.acme.salary.authentication.application;

/**
 * Raised when credential verification fails due to an authentication backend or infrastructure fault.
 */
public final class AuthenticationInfrastructureException extends RuntimeException {

    public AuthenticationInfrastructureException(Throwable cause) {
        super("Authentication backend failure", cause);
    }
}
