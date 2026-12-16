package com.settleguard.reconciliation;

import com.settleguard.statements.ProviderSettlement;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class ReconciliationViews {
    private ReconciliationViews() {
    }

    public record Run(UUID id, UUID internalBatchId, UUID providerBatchId, Instant windowStart, Instant windowEnd,
                      String ruleVersion, Instant createdAt, Instant completedAt, int internalRows, int providerRows,
                      int totalReferences, Map<ReconciliationCategory, Integer> counts) {
        public Run {
            var ordered = new EnumMap<ReconciliationCategory, Integer>(ReconciliationCategory.class);
            ordered.putAll(counts);
            counts = Collections.unmodifiableMap(ordered);
        }
    }

    public record Result(UUID id, int ordinal, String reference, ReconciliationCategory category,
                         ReconciliationRule ruleCode, String expectedAmount, String actualAmount, String amountDelta,
                         ProviderSettlement.Status expectedStatus, ProviderSettlement.Status actualStatus,
                         List<ReconciliationResult.Mismatch> mismatches,
                         List<ReconciliationResult.Candidate> internalCandidates,
                         List<ReconciliationResult.Candidate> providerCandidates, String explanation) {
        public Result {
            mismatches = List.copyOf(mismatches);
            internalCandidates = List.copyOf(internalCandidates);
            providerCandidates = List.copyOf(providerCandidates);
        }
    }

    public record Page(List<Result> items, int page, int size, long totalElements, int totalPages) {
        public Page {
            items = List.copyOf(items);
        }
    }

    public record Outcome(Run run, boolean created) {
    }

    public record RunItem(UUID id, UUID internalBatchId, UUID providerBatchId, Instant windowStart, Instant windowEnd,
                          String ruleVersion, Instant completedAt) {}

    public record Finding(UUID runId, String ruleVersion, Result result) {}

    public record ReportRow(int ordinal, String reference, String category, String ruleCode,
                            BigDecimal expectedAmount, BigDecimal actualAmount, BigDecimal amountDelta,
                            String expectedStatus, String actualStatus) {
    }
}
