package com.settleguard.reconciliation;

public enum ReconciliationCategory {
    MATCHED,
    MISSING_INTERNAL,
    MISSING_EXTERNAL,
    AMOUNT_MISMATCH,
    STATUS_MISMATCH,
    DUPLICATE_REFERENCE,
    AMBIGUOUS,
    INVALID_RECORD
}
