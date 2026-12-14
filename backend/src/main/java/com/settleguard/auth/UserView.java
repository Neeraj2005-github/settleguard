package com.settleguard.auth;

import java.time.Instant;
import java.util.UUID;

public record UserView(UUID id, String username, Role role, boolean active, Instant createdAt, Instant updatedAt) {
}
