package com.settleguard.reconciliation;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface ReconciliationResultRepository extends Repository<ReconciliationResultEntity, UUID> {
    @Query("""
            select r.category from ReconciliationResultEntity r
            where r.organizationId = :org and r.id = :id and exists (
                select 1 from ReconciliationRunEntity run
                where run.organizationId = :org and run.id = r.runId and run.completedAt is not null
            )
            """)
    Optional<ReconciliationCategory> findCompletedCategory(UUID org, UUID id);

    List<ReconciliationResultEntity> findByOrganizationIdAndRunIdOrderByOrdinal(
            UUID organizationId, UUID runId, Pageable pageable);

    List<ReconciliationResultEntity> findByOrganizationIdAndRunIdAndCategoryOrderByOrdinal(
            UUID organizationId, UUID runId, ReconciliationCategory category, Pageable pageable);

    long countByOrganizationIdAndRunId(UUID organizationId, UUID runId);

    long countByOrganizationIdAndRunIdAndCategory(UUID organizationId, UUID runId, ReconciliationCategory category);

    @Query("""
            select r.category as category, count(r) as total from ReconciliationResultEntity r
            where r.organizationId = :organizationId and r.runId = :runId
            group by r.category
            """)
    List<CategoryCount> counts(UUID organizationId, UUID runId);

    interface CategoryCount {
        ReconciliationCategory getCategory();
        long getTotal();
    }
}
