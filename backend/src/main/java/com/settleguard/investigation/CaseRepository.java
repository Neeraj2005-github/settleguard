package com.settleguard.investigation;

import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

interface CaseRepository extends Repository<InvestigationCase, UUID> {
    Optional<InvestigationCase> findByOrganizationIdAndId(UUID org, UUID id);
    Optional<InvestigationCase> findByOrganizationIdAndResultId(UUID org, UUID resultId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update InvestigationCase c set c.version = c.version + 1, c.updatedAt = :now
            where c.organizationId = :org and c.id = :id and c.version = :expected
            """)
    int advanceForNote(UUID org, UUID id, long expected, Instant now);
}
