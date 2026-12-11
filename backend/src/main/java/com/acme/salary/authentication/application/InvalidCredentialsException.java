package com.acme.salary.authentication.application;

/**
 * Raised when submitted HR credentials fail authentication.
 */
public final class InvalidCredentialsException extends RuntimeException {

    public InvalidCredentialsException() {
        super("Invalid username or password");
    }
}
