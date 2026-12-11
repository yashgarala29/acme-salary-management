package com.acme.salary.authentication;

import java.security.Principal;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class SessionController {

    private final RevokedTokens revokedTokens;

    SessionController(RevokedTokens revokedTokens) {
        this.revokedTokens = revokedTokens;
    }

    @PostMapping("/api/v1/auth/logout")
    ResponseEntity<Void> logout(@AuthenticationPrincipal Jwt token) {
        revokedTokens.revoke(token);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @GetMapping("/api/v1/session")
    ResponseEntity<SessionView> session(Principal principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new SessionView(principal.getName()));
    }

    record SessionView(String actor) {}
}
