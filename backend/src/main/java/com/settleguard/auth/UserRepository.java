package com.settleguard.auth;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface UserRepository extends Repository<UserAccount, UUID> {
    Optional<UserAccount> findByOrganizationIdAndId(UUID organizationId, UUID id);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from UserAccount u where u.organizationId = :org and u.id = :id")
    Optional<UserAccount> lockScoped(UUID org, UUID id);
    Optional<UserAccount> findByOrganizationIdAndUsername(UUID organizationId, String username);
    long countByOrganizationId(UUID organizationId);
    List<UserAccount> findByOrganizationIdOrderByUsername(UUID organizationId, Pageable pageable);

    long countByOrganizationIdAndRoleAndActiveTrue(UUID organizationId, Role role);

    List<UserAccount> findByOrganizationIdAndRoleAndActiveTrueOrderByUsername(UUID organizationId, Role role, Pageable page);

    @Modifying(clearAutomatically = true)
    @Query("""
            update UserAccount u set u.passwordHash = :hash, u.credentialVersion = u.credentialVersion + 1,
                 u.updatedAt = current_timestamp
            where u.organizationId = :org and u.id = :id and u.active = true and u.credentialVersion = :version
            """)
    int replacePassword(UUID org, UUID id, long version, String hash);

    @Modifying(clearAutomatically = true)
    @Query("""
            update UserAccount u set u.active = false, u.credentialVersion = u.credentialVersion + 1,
                 u.updatedAt = current_timestamp
            where u.organizationId = :org and u.id = :id and u.active = true and u.role = :role
            """)
    int deactivate(UUID org, UUID id, Role role);
}
