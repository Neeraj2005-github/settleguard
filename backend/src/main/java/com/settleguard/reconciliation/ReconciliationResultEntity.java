package com.settleguard.reconciliation;

import com.settleguard.statements.ProviderSettlement;
import com.settleguard.transactions.InternalPayment;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "reconciliation_results")
class ReconciliationResultEntity {
    @Id
    private UUID id;

    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    @Column(name = "run_id", nullable = false)
    private UUID runId;

    @Column(nullable = false, length = 64)
    private String reference;

    @Column(nullable = false)
    private int ordinal;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private ReconciliationCategory category;

    @Enumerated(EnumType.STRING)
    @Column(name = "rule_code", nullable = false, length = 40)
    private ReconciliationRule ruleCode;

    @Column(name = "expected_amount", precision = 19, scale = 2)
    private BigDecimal expectedAmount;

    @Column(name = "actual_amount", precision = 19, scale = 2)
    private BigDecimal actualAmount;

    @Column(name = "amount_delta", precision = 19, scale = 2)
    private BigDecimal amountDelta;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "evidence_json", nullable = false, columnDefinition = "jsonb")
    private StoredEvidence evidence;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private Instant createdAt;

    protected ReconciliationResultEntity() {
    }

    ReconciliationResultEntity(UUID organizationId, UUID runId, ReconciliationResult result) {
        id = UUID.randomUUID();
        this.organizationId = organizationId;
        this.runId = runId;
        reference = result.reference();
        ordinal = result.ordinal();
        category = result.category();
        ruleCode = result.rule();
        var source = result.evidence();
        var pair = source.comparison();
        expectedAmount = pair == null ? null : pair.expectedAmount();
        actualAmount = pair == null ? null : pair.actualAmount();
        amountDelta = pair == null ? null : pair.amountDelta();
        evidence = new StoredEvidence(source.internalCandidates(), source.providerCandidates(),
                source.internalCandidateCount(), source.providerCandidateCount(),
                pair == null ? null : pair.internalStatus(),
                pair == null ? null : pair.expectedStatus(), pair == null ? null : pair.actualStatus(),
                source.mismatches(), source.explanation());
    }

    ReconciliationViews.Result toView() {
        return new ReconciliationViews.Result(id, ordinal, reference, category, ruleCode, money(expectedAmount),
                money(actualAmount), money(amountDelta), evidence.expectedStatus(), evidence.actualStatus(),
                evidence.mismatches(), evidence.internalCandidates(), evidence.providerCandidates(), evidence.explanation());
    }

    UUID runId() { return runId; }

    private static String money(BigDecimal amount) {
        return amount == null ? null : amount.toPlainString();
    }

    public record StoredEvidence(List<ReconciliationResult.Candidate> internalCandidates,
                                 List<ReconciliationResult.Candidate> providerCandidates,
                                 int internalCandidateCount, int providerCandidateCount,
                                 InternalPayment.Status internalStatus, ProviderSettlement.Status expectedStatus,
                                 ProviderSettlement.Status actualStatus,
                                 List<ReconciliationResult.Mismatch> mismatches, String explanation) {
    }
}
