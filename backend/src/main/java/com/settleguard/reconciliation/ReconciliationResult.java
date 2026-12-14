package com.settleguard.reconciliation;

import com.settleguard.statements.ProviderSettlement;
import com.settleguard.transactions.InternalPayment;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record ReconciliationResult(int ordinal, String reference, ReconciliationRule rule,
                                   RuleVersion ruleVersion, Evidence evidence) {
    public ReconciliationCategory category() {
        return rule.category();
    }

    public record Candidate(UUID id, int rowNumber) {
    }

    public enum Mismatch {
        GROSS_AMOUNT, STATUS
    }

    public record Comparison(BigDecimal expectedAmount, BigDecimal actualAmount, BigDecimal amountDelta,
                             InternalPayment.Status internalStatus, ProviderSettlement.Status expectedStatus,
                             ProviderSettlement.Status actualStatus) {
    }

    /** Comparison is null unless there is exactly one eligible candidate from each source. */
    public record Evidence(List<Candidate> internalCandidates, List<Candidate> providerCandidates,
                           Comparison comparison, List<Mismatch> mismatches, String explanation) {
        public Evidence {
            internalCandidates = List.copyOf(internalCandidates);
            providerCandidates = List.copyOf(providerCandidates);
            mismatches = List.copyOf(mismatches);
        }

        public int internalCandidateCount() {
            return internalCandidates.size();
        }

        public int providerCandidateCount() {
            return providerCandidates.size();
        }
    }
}
