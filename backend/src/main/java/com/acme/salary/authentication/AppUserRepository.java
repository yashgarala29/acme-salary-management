package com.acme.salary.authentication;

import java.util.Optional;

import org.springframework.data.repository.Repository;

interface AppUserRepository extends Repository<AppUser, Long> {

    Optional<AppUser> findByUsername(String username);
}
