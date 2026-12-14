package com.settleguard.reconciliation;

public final class ReconciliationFailure extends RuntimeException {
    public enum Code {
        BATCH_NOT_FOUND, WRONG_BATCH_TYPE, RUN_NOT_FOUND
    }

    private final Code code;

    ReconciliationFailure(Code code) {
        super(switch (code) {
            case BATCH_NOT_FOUND -> "Batch not found.";
            case WRONG_BATCH_TYPE -> "Select an internal batch and a provider batch in their respective fields.";
            case RUN_NOT_FOUND -> "Reconciliation run not found.";
        });
        this.code = code;
    }

    public Code code() {
        return code;
    }
}
