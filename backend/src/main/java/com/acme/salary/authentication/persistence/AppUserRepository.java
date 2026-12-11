package com.acme.salary.authentication.persistence;

import java.util.Optional;

import org.springframework.data.repository.Repository;

/**
 * Narrow Spring Data repository for looking up HR login accounts.
 */
interface AppUserRepository extends Repository<AppUser, Long> {

    Optional<AppUser> findByUsername(String username);
}
