package com.settleguard.audit;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

public record AuditView(UUID id, UUID actorId, AuditAction action, long caseVersion,
                        Map<String, Object> beforeState, Map<String, Object> afterState, Instant createdAt) {
    public AuditView {
        beforeState = beforeState == null ? null : Collections.unmodifiableMap(new LinkedHashMap<>(beforeState));
        afterState = Collections.unmodifiableMap(new LinkedHashMap<>(afterState));
    }
}
