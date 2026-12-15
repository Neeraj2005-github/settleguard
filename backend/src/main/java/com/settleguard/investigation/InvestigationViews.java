package com.settleguard.investigation;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class InvestigationViews {
    private InvestigationViews() {
    }

    public record Case(UUID id, UUID resultId, CaseStatus status, UUID assigneeId,
                       String resolutionReason, long version, Instant createdAt, Instant updatedAt) {
    }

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
