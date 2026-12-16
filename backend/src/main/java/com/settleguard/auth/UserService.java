package com.settleguard.auth;

import com.settleguard.common.ApiFailure;
import com.settleguard.common.DiscoveryPage;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class UserService {
    @Transactional(propagation = Propagation.MANDATORY)
    public void requireActiveOperatorForAssignment(UUID org, UUID id) {
        var user = users.lockScoped(org, id)
                .orElseThrow(() -> new ApiFailure(404, "ASSIGNEE_NOT_FOUND", "Assignee not found."));
        if (!user.active || user.role != Role.OPERATOR) {
            throw new ApiFailure(409, "ASSIGNEE_INACTIVE", "The assignee must be an active operator.");
        }
    }

    private final UserRepository users;
    private final JdbcClient jdbc;
    private final PasswordEncoder passwords;
    private final String dummyHash;

    UserService(UserRepository users, JdbcClient jdbc, PasswordEncoder passwords) {
        this.users = users;
        this.jdbc = jdbc;
        this.passwords = passwords;
        this.dummyHash = passwords.encode(UUID.randomUUID().toString());
    }

    public Optional<AccountPrincipal> current(UUID organizationId, UUID id, long credentialVersion) {
        if (!AccountPrincipal.DEMO_ORGANIZATION.equals(organizationId)) {
            return Optional.empty();
        }
        return users.findByOrganizationIdAndId(organizationId, id)
                .filter(user -> user.active && user.credentialVersion == credentialVersion)
                .map(UserAccount::principal);
    }

    Optional<AccountPrincipal> authenticate(String username, String password) {
        if (!Passwords.valid(password)) {
            return Optional.empty();
        }
        var found = users.findByOrganizationIdAndUsername(AccountPrincipal.DEMO_ORGANIZATION, username);
        boolean matches = passwords.matches(password, found.map(user -> user.passwordHash).orElse(dummyHash));
        return matches ? found.filter(user -> user.active).map(UserAccount::principal) : Optional.empty();
    }

    @Transactional
    public UserView createOperator(AccountPrincipal actor, String username, String password) {
        requireAdmin(actor);
        String normalized = Passwords.username(username);
        Passwords.require(password);
        UUID id = UUID.randomUUID();
        int inserted = jdbc.sql("""
                INSERT INTO users (id, organization_id, username, password_hash, role)
                VALUES (:id, :org, :name, :hash, 'OPERATOR')
                ON CONFLICT ON CONSTRAINT uq_users_organization_username DO NOTHING
                """)
                .param("id", id).param("org", actor.organizationId()).param("name", normalized)
                .param("hash", passwords.encode(password)).update();
        if (inserted != 1) {
            throw new ApiFailure(409, "USERNAME_EXISTS", "Username already exists.");
        }
        return requireUser(actor.organizationId(), id).view();
    }

    @Transactional(readOnly = true)
    public UserView get(AccountPrincipal actor, UUID id) {
        requireAdmin(actor);
        return requireUser(actor.organizationId(), id).view();
    }

    @Transactional(readOnly = true)
    public Profile profile(AccountPrincipal actor) {
        var user = requireUser(actor.organizationId(), actor.id());
        if (!user.active || user.credentialVersion != actor.credentialVersion()) {
            throw new ApiFailure(401, "UNAUTHENTICATED", "A valid bearer token is required.");
        }
        return new Profile(actor.id(), user.username, user.role, actor.organizationId());
    }

    @Transactional(readOnly = true)
    public DiscoveryPage<Assignee> assignees(AccountPrincipal actor, PageRequest page) {
        if (actor.role() != Role.OPERATOR) throw new ApiFailure(403, "FORBIDDEN", "Access is denied.");
        var organization = actor.organizationId();
        return DiscoveryPage.read(page, users.countByOrganizationIdAndRoleAndActiveTrue(organization, Role.OPERATOR),
                () -> users.findByOrganizationIdAndRoleAndActiveTrueOrderByUsername(organization, Role.OPERATOR, page)
                        .stream().map(user -> new Assignee(user.id, user.username)).toList());
    }

    public record Profile(UUID id, String username, Role role, UUID organizationId) {}

    public record Assignee(UUID id, String username) {}

    @Transactional(readOnly = true)
    public UserPage list(AccountPrincipal actor, int page, int size) {
        requireAdmin(actor);
        long total = users.countByOrganizationId(actor.organizationId());
        int pages = (int) Math.ceilDiv(total, size);
        var items = page >= pages ? List.<UserView>of()
                : users.findByOrganizationIdOrderByUsername(actor.organizationId(), PageRequest.of(page, size))
                    .stream().map(UserAccount::view).toList();
        return new UserPage(items, page, size, total, pages);
    }

    @Transactional
    public UserView deactivate(AccountPrincipal actor, UUID id) {
        requireAdmin(actor);
        var user = requireUser(actor.organizationId(), id);
        if (user.role != Role.OPERATOR) {
            throw new ApiFailure(409, "USER_NOT_OPERATOR", "Only operator accounts can be deactivated.");
        }
        if (user.active) {
            users.deactivate(actor.organizationId(), id, Role.OPERATOR);
        }
        return requireUser(actor.organizationId(), id).view();
    }

    @Transactional
    public void changePassword(AccountPrincipal actor, String current, String replacement) {
        Passwords.require(current);
        Passwords.require(replacement);
        if (current.equals(replacement)) {
            throw new IllegalArgumentException("The replacement password must be different.");
        }
        var user = requireUser(actor.organizationId(), actor.id());
        if (!user.active || user.credentialVersion != actor.credentialVersion()) {
            throw changed();
        }
        if (!passwords.matches(current, user.passwordHash)) {
            throw new ApiFailure(409, "CURRENT_PASSWORD_INVALID", "Current password is incorrect.");
        }
        if (users.replacePassword(actor.organizationId(), actor.id(), actor.credentialVersion(),
                passwords.encode(replacement)) != 1) {
            throw changed();
        }
    }

    private static void requireAdmin(AccountPrincipal actor) {
        if (actor.role() != Role.ADMIN) {
            throw new ApiFailure(403, "FORBIDDEN", "Access is denied.");
        }
    }

    private static ApiFailure changed() {
        return new ApiFailure(409, "CREDENTIALS_CHANGED", "Credentials changed. Sign in again.");
    }

    private UserAccount requireUser(UUID organizationId, UUID id) {
        return users.findByOrganizationIdAndId(organizationId, id)
                .orElseThrow(() -> new ApiFailure(404, "USER_NOT_FOUND", "User not found."));
    }

    public record UserPage(List<UserView> items, int page, int size, long totalElements, int totalPages) {
    }
}
