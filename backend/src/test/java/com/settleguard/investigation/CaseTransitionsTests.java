package com.settleguard.investigation;

import com.settleguard.common.ApiFailure;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CaseTransitionsTests {
    @Test
    void enforcesEveryPairInTheTransitionMatrix() {
        var allowed = Map.of(CaseStatus.OPEN, CaseStatus.IN_REVIEW, CaseStatus.IN_REVIEW, CaseStatus.RESOLVED,
                CaseStatus.RESOLVED, CaseStatus.REOPENED, CaseStatus.REOPENED, CaseStatus.IN_REVIEW);
        for (CaseStatus from : CaseStatus.values()) {
            for (CaseStatus to : CaseStatus.values()) {
                if (allowed.get(from) == to) {
                    assertDoesNotThrow(() -> CaseTransitions.validate(from, to, "A reason."));
                } else {
                    assertEquals("INVALID_TRANSITION",
                            assertThrows(ApiFailure.class, () -> CaseTransitions.validate(from, to, null)).code());
                }
            }
        }
    }

    @Test
    void requiresAReasonToResolveAndReopen() {
        assertEquals(400, assertThrows(ApiFailure.class,
                () -> CaseTransitions.validate(CaseStatus.IN_REVIEW, CaseStatus.RESOLVED, null)).status());
        assertEquals(400, assertThrows(ApiFailure.class,
                () -> CaseTransitions.validate(CaseStatus.RESOLVED, CaseStatus.REOPENED, null)).status());
        assertDoesNotThrow(() -> CaseTransitions.validate(CaseStatus.OPEN, CaseStatus.IN_REVIEW, null));
    }
}
