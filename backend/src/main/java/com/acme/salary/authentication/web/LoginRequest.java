package com.acme.salary.authentication.web;

/**
 * Request payload for {@code POST /api/v1/auth/login}.
 */
public record LoginRequest(String username, String password) {}
