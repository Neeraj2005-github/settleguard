package com.settleguard.auth;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "users")
class UserAccount {
    @Id
    UUID id;

    @Column(name = "organization_id", nullable = false)
    UUID organizationId;

    @Column(nullable = false, length = 64)
    String username;

    @Column(name = "password_hash", nullable = false, length = 100)
    String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    Role role;

    @Column(nullable = false)
    boolean active;

    @Column(name = "credential_version", nullable = false)
    long credentialVersion;

    @Column(name = "created_at", nullable = false)
    Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    Instant updatedAt;

    protected UserAccount() {
    }

    UserView view() {
        return new UserView(id, username, role, active, createdAt, updatedAt);
    }

    AccountPrincipal principal() {
        return new AccountPrincipal(id, organizationId, role, credentialVersion);
    }
}
