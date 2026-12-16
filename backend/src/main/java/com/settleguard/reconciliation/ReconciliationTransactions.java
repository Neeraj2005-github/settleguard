package com.settleguard.reconciliation;

import com.settleguard.common.DiscoveryPage;
import java.util.Map;
import java.util.stream.Collectors;

import jakarta.persistence.EntityManager;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumMap;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
class ReconciliationTransactions {
    @Transactional(readOnly = true)
    public Optional<ReconciliationCategory> findResultCategory(UUID org, UUID id) {
        return results.findCompletedCategory(org, id);
    }

    private final ReconciliationRunClaim claim;
    private final ReconciliationRunRepository runs;
    private final ReconciliationResultRepository results;
    private final EntityManager entities;

    ReconciliationTransactions(ReconciliationRunClaim claim, ReconciliationRunRepository runs,
                               ReconciliationResultRepository results, EntityManager entities) {
        this.claim = claim;
        this.runs = runs;
        this.results = results;
        this.entities = entities;
    }

    @Transactional(readOnly = true)
    public Optional<ReconciliationViews.Run> find(RunIdentity key) {
        return completed(key).map(run -> summary(key.organizationId(), run));
    }

    @Transactional(readOnly = true)
    public ReconciliationViews.Run get(UUID organizationId, UUID id) {
        return summary(organizationId, requireRun(organizationId, id));
    }

    @Transactional(readOnly = true)
    public DiscoveryPage<ReconciliationViews.RunItem> list(UUID organization, PageRequest page) {
        return DiscoveryPage.read(page, runs.countByOrganizationIdAndCompletedAtIsNotNull(organization),
                () -> runs.findByOrganizationIdAndCompletedAtIsNotNullOrderByCompletedAtDescIdDesc(organization, page)
                        .stream().map(ReconciliationRunEntity::item).toList());
    }

    @Transactional(readOnly = true)
    public Optional<ReconciliationViews.Finding> finding(UUID organization, UUID id) {
        return results.findByOrganizationIdAndId(organization, id).map(result -> {
            var run = requireRun(organization, result.runId()).item();
            return new ReconciliationViews.Finding(run.id(), run.ruleVersion(), result.toView());
        });
    }

    @Transactional(readOnly = true)
    public Map<UUID, String> references(UUID organization, List<UUID> ids) {
        if (ids.isEmpty()) return Map.of();
        return results.references(organization, ids).stream().collect(Collectors.toMap(
                ReconciliationResultRepository.Reference::getId, ReconciliationResultRepository.Reference::getReference));
    }

    @Transactional(readOnly = true)
    public List<ReconciliationViews.ReportRow> reportRows(UUID organizationId, UUID id) {
        requireRun(organizationId, id);
        return results.reportRows(organizationId, id).stream()
                .map(row -> new ReconciliationViews.ReportRow(row.getOrdinal(), row.getReference(), row.getCategory(),
                        row.getRuleCode(), row.getExpectedAmount(), row.getActualAmount(), row.getAmountDelta(),
                        row.getExpectedStatus(), row.getActualStatus()))
                .toList();
    }

    @Transactional(readOnly = true)
    public ReconciliationViews.Page page(UUID organizationId, UUID id, ReconciliationCategory category, int page, int size) {
        requireRun(organizationId, id);
        long total = category == null ? results.countByOrganizationIdAndRunId(organizationId, id)
                : results.countByOrganizationIdAndRunIdAndCategory(organizationId, id, category);
        int totalPages = (int) Math.ceilDiv(total, size);
        if (page >= totalPages) {
            return new ReconciliationViews.Page(List.of(), page, size, total, totalPages);
        }
        var limit = PageRequest.of(page, size);
        var rows = category == null ? results.findByOrganizationIdAndRunIdOrderByOrdinal(organizationId, id, limit)
                : results.findByOrganizationIdAndRunIdAndCategoryOrderByOrdinal(organizationId, id, category, limit);
        return new ReconciliationViews.Page(rows.stream().map(ReconciliationResultEntity::toView).toList(),
                page, size, total, totalPages);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReconciliationViews.Outcome persist(RunIdentity key, ReconciliationOutput output) {
        if (output.ruleVersion() != key.ruleVersion() || !output.window().equals(key.window())) {
            throw new IllegalStateException("Engine output does not match run identity");
        }
        var inserted = claim.insert(key, output.summary());
        if (inserted.isEmpty()) {
            // The claim waited on the winner. A new READ COMMITTED statement sees its committed run.
            var existing = completed(key).orElseThrow();
            return new ReconciliationViews.Outcome(summary(key.organizationId(), existing), false);
        }
        UUID id = inserted.orElseThrow();
        int pending = 0;
        for (var result : output.results()) {
            entities.persist(new ReconciliationResultEntity(key.organizationId(), id, result));
            if (++pending == 50) {
                entities.flush();
                entities.clear();
                pending = 0;
            }
        }
        entities.flush();
        claim.complete(key.organizationId(), id);
        return new ReconciliationViews.Outcome(summary(key.organizationId(), requireRun(key.organizationId(), id)), true);
    }

    private Optional<ReconciliationRunEntity> completed(RunIdentity key) {
        return runs.findCompleted(key.organizationId(), key.internalBatchId(), key.providerBatchId(),
                key.window().start(), key.window().end(), key.ruleVersion().code());
    }

    private ReconciliationRunEntity requireRun(UUID organizationId, UUID id) {
        return runs.findByOrganizationIdAndIdAndCompletedAtIsNotNull(organizationId, id)
                .orElseThrow(() -> new ReconciliationFailure(ReconciliationFailure.Code.RUN_NOT_FOUND));
    }

    private ReconciliationViews.Run summary(UUID organizationId, ReconciliationRunEntity run) {
        var counts = new EnumMap<ReconciliationCategory, Integer>(ReconciliationCategory.class);
        for (var category : ReconciliationCategory.values()) {
            counts.put(category, 0);
        }
        int total = 0;
        for (var group : results.counts(organizationId, run.id())) {
            int n = Math.toIntExact(group.getTotal());
            counts.put(group.getCategory(), n);
            total += n;
        }
        return run.toView(total, counts);
    }
}
