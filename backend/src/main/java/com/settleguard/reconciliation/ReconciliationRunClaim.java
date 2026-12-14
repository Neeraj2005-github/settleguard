package com.settleguard.reconciliation;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

@Repository
class ReconciliationRunClaim {
    private final JdbcClient jdbc;

    ReconciliationRunClaim(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Optional<UUID> insert(RunIdentity key, ReconciliationOutput.Summary summary) {
        return jdbc.sql("""
                INSERT INTO reconciliation_runs (id, organization_id, internal_batch_id, provider_batch_id,
                                                 window_start, window_end, rule_version, internal_rows, provider_rows)
                VALUES (:id, :org, :internal, :provider, :start, :end, :version, :internalRows, :providerRows)
                ON CONFLICT ON CONSTRAINT uq_reconciliation_run_identity DO NOTHING
                RETURNING id
                """)
                .param("id", UUID.randomUUID())
                .param("org", key.organizationId())
                .param("internal", key.internalBatchId())
                .param("provider", key.providerBatchId())
                .param("start", key.window().start().atOffset(ZoneOffset.UTC))
                .param("end", key.window().end().atOffset(ZoneOffset.UTC))
                .param("version", key.ruleVersion().code())
                .param("internalRows", summary.internalRows())
                .param("providerRows", summary.providerRows())
                .query(UUID.class)
                .optional();
    }

    void complete(UUID organizationId, UUID id) {
        int updated = jdbc.sql("""
                UPDATE reconciliation_runs SET completed_at = GREATEST(created_at, clock_timestamp())
                WHERE organization_id = :org AND id = :id AND completed_at IS NULL
                """).param("org", organizationId).param("id", id).update();
        if (updated != 1) {
            throw new IllegalStateException("Reconciliation run could not be completed");
        }
    }
}
