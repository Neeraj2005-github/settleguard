package com.settleguard.investigation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "investigation_cases")
class InvestigationCase {
    @Id
    private UUID id;
    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;
    @Column(name = "result_id", nullable = false)
    private UUID resultId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private CaseStatus status;
    @Column(name = "assignee_id")
    private UUID assigneeId;
    @Column(name = "resolution_reason", length = 500)
    private String resolutionReason;
    @Version
    @Column(nullable = false)
    private long version;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected InvestigationCase() {
    }

    CaseStatus status() {
        return status;
    }

    UUID assigneeId() {
        return assigneeId;
    }

    long version() {
        return version;
    }

    void update(CaseStatus next, UUID assignee, String reason, Instant now) {
        if (next != null) {
            status = next;
            resolutionReason = next == CaseStatus.RESOLVED ? reason : null;
        }
        assigneeId = assignee;
        updatedAt = now;
    }

    Map<String, Object> snapshot() {
        var state = new LinkedHashMap<String, Object>();
        state.put("status", status.name());
        state.put("assigneeId", assigneeId == null ? null : assigneeId.toString());
        state.put("resolutionReason", resolutionReason);
        return state;
    }

    InvestigationViews.Case view() {
        return new InvestigationViews.Case(id, resultId, status, assigneeId, resolutionReason, version, createdAt, updatedAt, null);
    }
}
