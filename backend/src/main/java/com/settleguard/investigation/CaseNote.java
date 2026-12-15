package com.settleguard.investigation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "case_notes")
class CaseNote {
    @Id
    private UUID id;
    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;
    @Column(name = "case_id", nullable = false)
    private UUID caseId;
    @Column(name = "author_id", nullable = false)
    private UUID authorId;
    @Column(nullable = false, length = 2000)
    private String body;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected CaseNote() {
    }

    CaseNote(UUID organizationId, UUID caseId, UUID authorId, String body, Instant createdAt) {
        this.id = UUID.randomUUID();
        this.organizationId = organizationId;
        this.caseId = caseId;
        this.authorId = authorId;
        this.body = body;
        this.createdAt = createdAt;
    }

    InvestigationViews.Note view() {
        return new InvestigationViews.Note(id, authorId, body, createdAt);
    }
}
