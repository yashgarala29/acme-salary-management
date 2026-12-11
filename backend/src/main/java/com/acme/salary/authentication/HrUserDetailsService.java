package com.acme.salary.authentication;

import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

@Slf4j
@Service
class HrUserDetailsService implements UserDetailsService {

    private final AppUserRepository users;

    HrUserDetailsService(AppUserRepository users) {
        this.users = users;
    }

    @Override
    public UserDetails loadUserByUsername(String username) {
        AppUser account = users.findByUsername(username)
                .orElseThrow(() -> {
                    log.debug("HR account lookup missed");
                    return new UsernameNotFoundException("HR account not found");
                });

        log.debug("Loaded HR account username={}", account.getUsername());
        return User.withUsername(account.getUsername())
                .password(account.getPasswordHash())
                .roles("HR")
                .build();
    }
}
