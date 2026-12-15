package com.settleguard.audit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "audit_events")
class AuditEvent {
    @Id
    private UUID id;
    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;
    @Column(name = "case_id", nullable = false)
    private UUID caseId;
    @Column(name = "actor_id", nullable = false)
    private UUID actorId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private AuditAction action;
    @Column(name = "case_version", nullable = false)
    private long caseVersion;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "before_state", columnDefinition = "jsonb")
    private Map<String, Object> beforeState;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "after_state", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> afterState;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected AuditEvent() {
    }

    AuditEvent(UUID organizationId, UUID caseId, UUID actorId, AuditAction action, long caseVersion,
               Map<String, Object> beforeState, Map<String, Object> afterState, Instant createdAt) {
        this.id = UUID.randomUUID();
        this.organizationId = organizationId;
        this.caseId = caseId;
        this.actorId = actorId;
        this.action = action;
        this.caseVersion = caseVersion;
        this.beforeState = beforeState;
        this.afterState = afterState;
        this.createdAt = createdAt;
    }

    AuditView view() {
        return new AuditView(id, actorId, action, caseVersion, beforeState, afterState, createdAt);
    }
}
