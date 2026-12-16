package com.settleguard.investigation;

import com.settleguard.audit.AuditAction;
import com.settleguard.audit.AuditService;
import com.settleguard.audit.AuditView;
import com.settleguard.auth.AccountPrincipal;
import com.settleguard.auth.Role;
import com.settleguard.auth.UserService;
import com.settleguard.common.ApiFailure;
import com.settleguard.common.DiscoveryPage;
import com.settleguard.reconciliation.ReconciliationCategory;
import com.settleguard.reconciliation.ReconciliationService;
import jakarta.persistence.EntityManager;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Page;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Service
class InvestigationService {
    private final CaseRepository cases;
    private final NoteRepository notes;
    private final AuditService audit;
    private final ReconciliationService reconciliation;
    private final UserService users;
    private final JdbcClient jdbc;
    private final EntityManager entities;
    private final Clock clock;

    InvestigationService(CaseRepository cases, NoteRepository notes, AuditService audit,
                         ReconciliationService reconciliation, UserService users, JdbcClient jdbc,
                         EntityManager entities, Clock clock) {
        this.cases = cases;
        this.notes = notes;
        this.audit = audit;
        this.reconciliation = reconciliation;
        this.users = users;
        this.jdbc = jdbc;
        this.entities = entities;
        this.clock = clock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public InvestigationViews.Opened open(AccountPrincipal actor, UUID resultId) {
        UUID org = operatorOrganization(actor);
        var category = reconciliation.findResultCategory(org, resultId)
                .orElseThrow(() -> new ApiFailure(404, "RESULT_NOT_FOUND", "Reconciliation result not found."));
        if (category == ReconciliationCategory.MATCHED || category == ReconciliationCategory.INVALID_RECORD) {
            throw new ApiFailure(409, "RESULT_NOT_INVESTIGABLE", "This result cannot be investigated.");
        }
        var inserted = jdbc.sql("""
                INSERT INTO investigation_cases (id, organization_id, result_id)
                VALUES (:id, :org, :result)
                ON CONFLICT ON CONSTRAINT uq_case_result DO NOTHING
                RETURNING id
                """).param("id", UUID.randomUUID()).param("org", org).param("result", resultId)
                .query(UUID.class).optional();
        var investigation = cases.findByOrganizationIdAndResultId(org, resultId).orElseThrow();
        var detail = investigation.view();
        if (inserted.isPresent()) {
            audit.append(actor, detail.id(), AuditAction.CASE_OPENED, detail.version(), null,
                    investigation.snapshot(), detail.createdAt());
        }
        return new InvestigationViews.Opened(detail, inserted.isPresent());
    }

    @Transactional(readOnly = true)
    public InvestigationViews.Case get(AccountPrincipal actor, UUID id) {
        return requireCase(operatorOrganization(actor), id).view();
    }

    @Transactional(readOnly = true)
    public InvestigationViews.Case detail(AccountPrincipal actor, UUID id) {
        UUID organization = operatorOrganization(actor);
        var detail = requireCase(organization, id).view();
        return detail.withFinding(reconciliation.finding(organization, detail.resultId()).orElseThrow());
    }

    @Transactional(readOnly = true)
    public DiscoveryPage<InvestigationViews.Item> list(AccountPrincipal actor, CaseStatus status, PageRequest page) {
        UUID organization = operatorOrganization(actor);
        long count = status == null ? cases.countByOrganizationId(organization)
                : cases.countByOrganizationIdAndStatus(organization, status);
        return DiscoveryPage.read(page, count, () -> {
            var rows = status == null ? cases.findByOrganizationIdOrderByUpdatedAtDescIdDesc(organization, page)
                    : cases.findByOrganizationIdAndStatusOrderByUpdatedAtDescIdDesc(organization, status, page);
            var details = rows.stream().map(InvestigationCase::view).toList();
            var references = reconciliation.references(organization, details.stream().map(InvestigationViews.Case::resultId).toList());
            return details.stream().map(detail -> new InvestigationViews.Item(detail.id(), references.get(detail.resultId()),
                    detail.status(), detail.assigneeId(), detail.version(), detail.updatedAt())).toList();
        });
    }

    @Transactional
    public InvestigationViews.Case update(AccountPrincipal actor, UUID id, Patch patch) {
        UUID org = operatorOrganization(actor);
        var investigation = requireCase(org, id);
        checkVersion(investigation, patch.expectedVersion());
        if (patch.status() != null) {
            CaseTransitions.validate(investigation.status(), patch.status(), patch.reason());
        }
        UUID assignee = patch.assigneeSpecified() ? patch.assigneeId() : investigation.assigneeId();
        if (patch.status() == null && java.util.Objects.equals(assignee, investigation.assigneeId())) {
            throw new ApiFailure(400, "NO_CHANGES", "Supply a change to the case.");
        }
        if (patch.assigneeSpecified() && assignee != null) {
            users.requireActiveOperatorForAssignment(org, assignee);
        }
        var before = investigation.snapshot();
        Instant at = now();
        investigation.update(patch.status(), assignee, patch.reason(), at);
        entities.flush();
        var after = investigation.snapshot();
        if (patch.reason() != null) {
            after.put("reason", patch.reason());
        }
        audit.append(actor, id, AuditAction.CASE_UPDATED, investigation.version(), before, after, at);
        return investigation.view();
    }

    @Transactional
    public InvestigationViews.AddedNote addNote(AccountPrincipal actor, UUID id, long expected, String body) {
        UUID org = operatorOrganization(actor);
        var investigation = requireCase(org, id);
        checkVersion(investigation, expected);
        var before = investigation.snapshot();
        Instant at = now();
        if (cases.advanceForNote(org, id, expected, at) != 1) {
            throw stale();
        }
        // The bulk update clears the persistence context. Read the database-assigned version.
        var updated = requireCase(org, id);
        var note = new CaseNote(org, id, actor.id(), body, at);
        entities.persist(note);
        var view = note.view();
        var after = updated.snapshot();
        after.put("noteId", view.id().toString());
        audit.append(actor, id, AuditAction.NOTE_ADDED, updated.version(), before, after, at);
        return new InvestigationViews.AddedNote(view, updated.version());
    }

    @Transactional(readOnly = true)
    public InvestigationViews.Page<InvestigationViews.Note> notes(AccountPrincipal actor, UUID id, PageRequest page) {
        UUID org = operatorOrganization(actor);
        requireCase(org, id);
        if (page.getOffset() > Integer.MAX_VALUE) {
            return emptyPastEnd(page, notes.countByOrganizationIdAndCaseId(org, id));
        }
        return view(notes.findByOrganizationIdAndCaseIdOrderByCreatedAtAscIdAsc(org, id, page).map(CaseNote::view));
    }

    @Transactional(readOnly = true)
    public InvestigationViews.Page<AuditView> audit(AccountPrincipal actor, UUID id, PageRequest page) {
        UUID org = operatorOrganization(actor);
        requireCase(org, id);
        return view(audit.history(org, id, page));
    }

    private static <T> InvestigationViews.Page<T> view(Page<T> page) {
        return new InvestigationViews.Page<>(page.getContent(), page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages());
    }

    private static <T> InvestigationViews.Page<T> emptyPastEnd(PageRequest page, long count) {
        return new InvestigationViews.Page<>(java.util.List.of(), page.getPageNumber(), page.getPageSize(),
                count, Math.toIntExact(Math.ceilDiv(count, page.getPageSize())));
    }

    private InvestigationCase requireCase(UUID org, UUID id) {
        return cases.findByOrganizationIdAndId(org, id)
                .orElseThrow(() -> new ApiFailure(404, "CASE_NOT_FOUND", "Investigation case not found."));
    }

    private static UUID operatorOrganization(AccountPrincipal actor) {
        if (actor.role() != Role.OPERATOR) {
            throw new ApiFailure(403, "FORBIDDEN", "Access is denied.");
        }
        return actor.organizationId();
    }

    private static void checkVersion(InvestigationCase investigation, long expected) {
        if (investigation.version() != expected) {
            throw stale();
        }
    }

    private static ApiFailure stale() {
        return new ApiFailure(409, "STALE_VERSION", "Reload the case before retrying.");
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    record Patch(long expectedVersion, CaseStatus status, boolean assigneeSpecified, UUID assigneeId, String reason) {
    }
}
