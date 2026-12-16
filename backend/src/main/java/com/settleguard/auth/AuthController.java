package com.settleguard.auth;

import com.settleguard.common.ApiFailure;
import com.settleguard.security.JwtTokens;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/v1/auth")
class AuthController {
    private final UserService users;
    private final JwtTokens tokens;
    private final LoginThrottle throttle;

    AuthController(UserService users, JwtTokens tokens, LoginThrottle throttle) {
        this.users = users;
        this.tokens = tokens;
        this.throttle = throttle;
    }

    @GetMapping("/me")
    ResponseEntity<UserService.Profile> me(@AuthenticationPrincipal AccountPrincipal actor) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(users.profile(actor));
    }

    @PostMapping(path = "/login", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<JwtTokens.AccessToken> login(@RequestBody JsonNode request, HttpServletRequest http) {
        AuthRequests.strings(request, "username", "password");
        String normalized;
        try {
            normalized = Passwords.username(request.path("username").asString());
        } catch (IllegalArgumentException ignored) {
            normalized = "!invalid";
        }

        var attempt = throttle.acquire(http.getRemoteAddr(), normalized);
        boolean failed = true;
        try {
            var account = users.authenticate(normalized, request.path("password").asString())
                    .orElseThrow(() -> new ApiFailure(401, "INVALID_CREDENTIALS", "Invalid credentials."));
            failed = false;
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(tokens.issue(account));
        } finally {
            throttle.finish(attempt, failed);
        }
    }

    @PostMapping(path = "/password", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Void> change(@AuthenticationPrincipal AccountPrincipal actor, @RequestBody JsonNode request) {
        AuthRequests.strings(request, "currentPassword", "newPassword");
        try {
            users.changePassword(actor, request.path("currentPassword").asString(), request.path("newPassword").asString());
        } catch (IllegalArgumentException e) {
            throw AuthRequests.invalid("Supply different passwords of 12–72 UTF-8 bytes.");
        }
        return ResponseEntity.noContent().build();
    }
}
