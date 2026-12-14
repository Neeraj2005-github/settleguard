package com.settleguard.reconciliation;

import static com.settleguard.reconciliation.ReconciliationCategory.AMBIGUOUS;
import static com.settleguard.reconciliation.ReconciliationCategory.AMOUNT_MISMATCH;
import static com.settleguard.reconciliation.ReconciliationCategory.DUPLICATE_REFERENCE;
import static com.settleguard.reconciliation.ReconciliationCategory.MATCHED;
import static com.settleguard.reconciliation.ReconciliationCategory.MISSING_EXTERNAL;
import static com.settleguard.reconciliation.ReconciliationCategory.MISSING_INTERNAL;
import static com.settleguard.reconciliation.ReconciliationCategory.STATUS_MISMATCH;

public enum ReconciliationRule {
    MULTIPLE_CANDIDATES_BOTH(AMBIGUOUS, "Both sources contain multiple eligible candidates."),
    DUPLICATE_INTERNAL_REFERENCE(DUPLICATE_REFERENCE, "The internal source contains multiple eligible candidates."),
    DUPLICATE_EXTERNAL_REFERENCE(DUPLICATE_REFERENCE, "The provider source contains multiple eligible candidates."),
    NO_INTERNAL_IN_WINDOW(MISSING_INTERNAL, "No eligible internal record was found in the reporting window."),
    NO_PROVIDER_IN_WINDOW(MISSING_EXTERNAL, "No eligible provider record was found in the reporting window."),
    GROSS_AMOUNT_DIFFERS(AMOUNT_MISMATCH, "The provider gross amount differs from the internal gross amount."),
    STATUS_INCOMPATIBLE(STATUS_MISMATCH, "The provider status differs from the expected status."),
    EXACT_AGREEMENT(MATCHED, "Gross amounts and compatible statuses agree for this reference.");

    private final ReconciliationCategory category;
    private final String explanation;

    ReconciliationRule(ReconciliationCategory category, String explanation) {
        this.category = category;
        this.explanation = explanation;
    }

    public ReconciliationCategory category() {
        return category;
    }

    public String explanation() {
        return explanation;
    }
}
