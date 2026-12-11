package com.acme.salary.authentication.application;

import java.time.Instant;

/**
 * Port for recording and querying revoked access token identifiers ({@code jti}).
 */
public interface TokenRevocationStore {

    /**
     * Marks the given token ID as revoked until its expiration instant.
     *
     * @param tokenId   unique token identifier ({@code jti})
     * @param expiresAt token expiration instant
     */
    void revoke(String tokenId, Instant expiresAt);

    /**
     * Returns whether the given token ID has been revoked.
     *
     * @param tokenId unique token identifier ({@code jti})
     * @return {@code true} if the token has been explicitly revoked
     */
    boolean isRevoked(String tokenId);
}
