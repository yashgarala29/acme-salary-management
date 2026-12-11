package com.acme.salary.authentication.web;

/**
 * Response payload for {@code GET /api/v1/session}.
 */
public record SessionView(String actor) {}
