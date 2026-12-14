package com.settleguard.auth;

import java.util.UUID;

public record AccountPrincipal(UUID id, UUID organizationId, Role role, long credentialVersion) {
    public static final UUID DEMO_ORGANIZATION = UUID.fromString("00000000-0000-4000-8000-000000000001");
}
