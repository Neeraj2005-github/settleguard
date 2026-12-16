package com.settleguard.reconciliation;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface ReconciliationResultRepository extends Repository<ReconciliationResultEntity, UUID> {
    Optional<ReconciliationResultEntity> findByOrganizationIdAndId(UUID organization, UUID id);

    @Query("""
            select r.id as id, r.reference as reference from ReconciliationResultEntity r
            where r.organizationId = :organization and r.id in :ids
            """)
    List<Reference> references(UUID organization, List<UUID> ids);

    interface Reference {
        UUID getId();
        String getReference();
    }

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

    @Query(value = """
            select r.ordinal, r.reference, r.category, r.rule_code as "ruleCode",
                   r.expected_amount as "expectedAmount", r.actual_amount as "actualAmount",
                   r.amount_delta as "amountDelta", r.evidence_json ->> 'expectedStatus' as "expectedStatus",
                   r.evidence_json ->> 'actualStatus' as "actualStatus"
            from reconciliation_results r
            where r.organization_id = :organizationId and r.run_id = :runId
            order by r.ordinal
            """, nativeQuery = true)
    List<ReportProjection> reportRows(UUID organizationId, UUID runId);

    interface ReportProjection {
        int getOrdinal();
        String getReference();
        String getCategory();
        String getRuleCode();
        BigDecimal getExpectedAmount();
        BigDecimal getActualAmount();
        BigDecimal getAmountDelta();
        String getExpectedStatus();
        String getActualStatus();
    }

    interface CategoryCount {
        ReconciliationCategory getCategory();
        long getTotal();
    }
}
