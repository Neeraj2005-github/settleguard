package com.settleguard.investigation;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.settleguard.reconciliation.ReconciliationViews;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class InvestigationViews {
    private InvestigationViews() {
    }

    public record Case(UUID id, UUID resultId, CaseStatus status, UUID assigneeId,
                       String resolutionReason, long version, Instant createdAt, Instant updatedAt,
                       @JsonInclude(JsonInclude.Include.NON_NULL) ReconciliationViews.Finding finding) {
        public Case withFinding(ReconciliationViews.Finding value) {
            return new Case(id, resultId, status, assigneeId, resolutionReason, version, createdAt, updatedAt, value);
        }
    }

    public record Item(UUID id, String reference, CaseStatus status, UUID assigneeId, long version, Instant updatedAt) {}

    public record Opened(Case detail, boolean created) {
    }

    public record Note(UUID id, UUID authorId, String body, Instant createdAt) {
    }

    public record AddedNote(Note note, long caseVersion) {
    }

    public record Page<T>(List<T> items, int page, int size, long totalElements, int totalPages) {
        public Page {
            items = List.copyOf(items);
        }
    }
}
