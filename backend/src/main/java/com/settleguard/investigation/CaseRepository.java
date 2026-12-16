package com.settleguard.investigation;

import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.time.Instant;
import java.util.Optional;
import java.util.List;
import org.springframework.data.domain.Pageable;
import java.util.UUID;

interface CaseRepository extends Repository<InvestigationCase, UUID> {
    long countByOrganizationId(UUID organization);
    long countByOrganizationIdAndStatus(UUID organization, CaseStatus status);
    List<InvestigationCase> findByOrganizationIdOrderByUpdatedAtDescIdDesc(UUID organization, Pageable page);
    List<InvestigationCase> findByOrganizationIdAndStatusOrderByUpdatedAtDescIdDesc(UUID organization, CaseStatus status, Pageable page);
    Optional<InvestigationCase> findByOrganizationIdAndId(UUID org, UUID id);
    Optional<InvestigationCase> findByOrganizationIdAndResultId(UUID org, UUID resultId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update InvestigationCase c set c.version = c.version + 1, c.updatedAt = :now
            where c.organizationId = :org and c.id = :id and c.version = :expected
            """)
    int advanceForNote(UUID org, UUID id, long expected, Instant now);
}
