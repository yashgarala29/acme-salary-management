package com.acme.salary.authentication;

import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

@Service
class HrUserDetailsService implements UserDetailsService {

    private final AppUserRepository users;

    HrUserDetailsService(AppUserRepository users) {
        this.users = users;
    }

    @Override
    public UserDetails loadUserByUsername(String username) {
        AppUser account = users.findByUsername(username)
                .orElseThrow(() -> new UsernameNotFoundException("HR account not found"));

        return User.withUsername(account.getUsername())
                .password(account.getPasswordHash())
                .roles("HR")
                .build();
    }
}
