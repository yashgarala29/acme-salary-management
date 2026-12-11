package com.acme.salary.authentication.web;

import java.security.Principal;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoint exposing the authenticated HR actor for the active bearer token.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/session")
class SessionController {

    @GetMapping
    ResponseEntity<SessionView> session(Principal principal) {
        log.debug("HR session checked for actor={}", principal.getName());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new SessionView(principal.getName()));
    }
}
