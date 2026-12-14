package com.settleguard.auth;

import com.settleguard.common.ApiFailure;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

import java.net.URI;
import java.util.Set;

@RestController
@RequestMapping("/api/v1/users")
class UserController {
    private final UserService users;

    UserController(UserService users) {
        this.users = users;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<UserView> create(@AuthenticationPrincipal AccountPrincipal actor, @RequestBody JsonNode request) {
        AuthRequests.strings(request, "username", "password");
        try {
            var user = users.createOperator(actor, request.path("username").asString(), request.path("password").asString());
            return ResponseEntity.created(URI.create("/api/v1/users/" + user.id())).body(user);
        } catch (IllegalArgumentException e) {
            throw AuthRequests.invalid("Supply a valid username and a password of 12–72 UTF-8 bytes.");
        }
    }

    @GetMapping
    UserService.UserPage list(@AuthenticationPrincipal AccountPrincipal actor, @RequestParam MultiValueMap<String, String> query) {
        if (!Set.of("page", "size").containsAll(query.keySet())
                || query.values().stream().anyMatch(values -> values.size() != 1)) {
            throw pagination();
        }
        int page = number(query.getFirst("page"), 0);
        int size = number(query.getFirst("size"), 25);
        if (size < 1 || size > 100) {
            throw pagination();
        }
        return users.list(actor, page, size);
    }

    @GetMapping("/{id}")
    UserView get(@AuthenticationPrincipal AccountPrincipal actor, @PathVariable String id) {
        return users.get(actor, AuthRequests.userId(id));
    }

    @PatchMapping(path = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    UserView deactivate(@AuthenticationPrincipal AccountPrincipal actor, @PathVariable String id,
                        @RequestBody JsonNode request) {
        var active = request.path("active");
        if (!request.isObject() || request.size() != 1 || !active.isBoolean() || active.asBoolean()) {
            throw AuthRequests.invalid("Supply only active set to false.");
        }
        return users.deactivate(actor, AuthRequests.userId(id));
    }

    private static int number(String value, int defaultValue) {
        if (value == null) {
            return defaultValue;
        }
        if (value.matches("[0-9]+")) {
            try {
                return Integer.parseInt(value);
            } catch (NumberFormatException ignored) {
                // Reject numeric overflow in the same way as invalid input.
            }
        }
        throw pagination();
    }

    private static ApiFailure pagination() {
        return new ApiFailure(400, "INVALID_PAGINATION", "Supply a nonnegative page and a size between 1 and 100.");
    }
}
