package com.settleguard.reconciliation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "reconciliation_runs")
class ReconciliationRunEntity {
    @Id
    private UUID id;

    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    @Column(name = "internal_batch_id", nullable = false)
    private UUID internalBatchId;

    @Column(name = "internal_source_type", nullable = false, length = 8)
    private String internalSourceType;

    @Column(name = "provider_batch_id", nullable = false)
    private UUID providerBatchId;

    @Column(name = "provider_source_type", nullable = false, length = 8)
    private String providerSourceType;

    @Column(name = "window_start", nullable = false)
    private Instant windowStart;

    @Column(name = "window_end", nullable = false)
    private Instant windowEnd;

    @Column(name = "rule_version", nullable = false, length = 32)
    private String ruleVersion;

    @Column(name = "internal_rows", nullable = false)
    private int internalRows;

    @Column(name = "provider_rows", nullable = false)
    private int providerRows;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected ReconciliationRunEntity() {
    }

    UUID id() {
        return id;
    }

    ReconciliationViews.RunItem item() {
        return new ReconciliationViews.RunItem(id, internalBatchId, providerBatchId, windowStart, windowEnd,
                ruleVersion, completedAt);
    }

    ReconciliationViews.Run toView(int total, Map<ReconciliationCategory, Integer> counts) {
        return new ReconciliationViews.Run(id, internalBatchId, providerBatchId, windowStart, windowEnd,
                ruleVersion, createdAt, completedAt, internalRows, providerRows, total, counts);
    }
}
