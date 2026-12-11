package com.acme.salary.authentication.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * JPA entity mapped to the {@code app_user} authentication table.
 */
@Entity
@Table(name = "app_user")
class AppUser {

    @Id
    private Long id;

    private String username;

    @Column(name = "password_hash")
    private String passwordHash;

    protected AppUser() {
    }

    String getUsername() {
        return username;
    }

    String getPasswordHash() {
        return passwordHash;
    }
}
