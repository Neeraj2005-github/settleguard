package com.settleguard.investigation;

import com.settleguard.common.ApiFailure;

final class CaseTransitions {
    private CaseTransitions() {
    }

    static void validate(CaseStatus current, CaseStatus next, String reason) {
        CaseStatus allowed = switch (current) {
            case OPEN, REOPENED -> CaseStatus.IN_REVIEW;
            case IN_REVIEW -> CaseStatus.RESOLVED;
            case RESOLVED -> CaseStatus.REOPENED;
        };
        if (next != allowed) {
            throw new ApiFailure(409, "INVALID_TRANSITION", "That case status transition is not allowed.");
        }
        if ((next == CaseStatus.RESOLVED || next == CaseStatus.REOPENED) && reason == null) {
            throw new ApiFailure(400, "INVALID_REQUEST", "A reason is required for this transition.");
        }
    }
}
