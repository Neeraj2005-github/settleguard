package com.settleguard.reconciliation;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.domain.Pageable;
import java.util.List;
import org.springframework.data.repository.Repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

interface ReconciliationRunRepository extends Repository<ReconciliationRunEntity, UUID> {
    long countByOrganizationIdAndCompletedAtIsNotNull(UUID organization);
    List<ReconciliationRunEntity> findByOrganizationIdAndCompletedAtIsNotNullOrderByCompletedAtDescIdDesc(
            UUID organization, Pageable page);

    Optional<ReconciliationRunEntity> findByOrganizationIdAndIdAndCompletedAtIsNotNull(UUID organizationId, UUID id);

    @Query("""
            select r from ReconciliationRunEntity r
            where r.organizationId = :organizationId and r.internalBatchId = :internalBatchId
              and r.providerBatchId = :providerBatchId and r.windowStart = :start and r.windowEnd = :end
              and r.ruleVersion = :version and r.completedAt is not null
            """)
    Optional<ReconciliationRunEntity> findCompleted(UUID organizationId, UUID internalBatchId, UUID providerBatchId,
                                                     Instant start, Instant end, String version);
}
