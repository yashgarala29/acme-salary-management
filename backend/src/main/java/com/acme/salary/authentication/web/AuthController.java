package com.acme.salary.authentication.web;

import java.util.Objects;

import com.acme.salary.authentication.application.AuthenticationService;
import com.acme.salary.authentication.application.IssuedToken;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints for HR authentication lifecycle ({@code /api/v1/auth/login} and {@code /api/v1/auth/logout}).
 */
@RestController
@RequestMapping("/api/v1/auth")
class AuthController {

    private final AuthenticationService authenticationService;

    AuthController(AuthenticationService authenticationService) {
        this.authenticationService = Objects.requireNonNull(authenticationService);
    }

    @PostMapping("/login")
    ResponseEntity<LoginResponse> login(@RequestBody LoginRequest request, HttpServletRequest httpRequest) {
        String username = request == null ? null : request.username();
        String password = request == null ? null : request.password();
        String clientAddress = httpRequest != null ? httpRequest.getRemoteAddr() : "local";
        IssuedToken issued = authenticationService.login(username, password, clientAddress);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(LoginResponse.from(issued));
    }

    @PostMapping("/logout")
    ResponseEntity<Void> logout(@AuthenticationPrincipal Jwt token) {
        if (token != null) {
            authenticationService.logout(token.getSubject(), token.getId(), token.getExpiresAt());
        }
        return ResponseEntity.noContent()
                .cacheControl(CacheControl.noStore())
                .build();
    }
}
