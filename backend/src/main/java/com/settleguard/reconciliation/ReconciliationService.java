package com.settleguard.reconciliation;

import com.settleguard.common.DiscoveryPage;
import org.springframework.data.domain.PageRequest;
import java.util.Map;

import com.settleguard.imports.ImportService;
import com.settleguard.imports.SourceType;
import com.settleguard.reconciliation.ReconciliationInput.SourceRecord;
import com.settleguard.statements.ProviderSettlementReader;
import com.settleguard.transactions.InternalPaymentReader;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;
import java.util.Optional;

@Service
public class ReconciliationService {
    public Optional<ReconciliationCategory> findResultCategory(UUID org, UUID id) {
        return transactions.findResultCategory(org, id);
    }

    private final ImportService imports;
    private final InternalPaymentReader internal;
    private final ProviderSettlementReader provider;
    private final ReconciliationTransactions transactions;
    private final ReconciliationEngine engine = new ReconciliationEngine();

    ReconciliationService(ImportService imports, InternalPaymentReader internal, ProviderSettlementReader provider,
                          ReconciliationTransactions transactions) {
        this.imports = imports;
        this.internal = internal;
        this.provider = provider;
        this.transactions = transactions;
    }

    public ReconciliationViews.Outcome run(UUID organizationId, UUID internalBatchId, UUID providerBatchId,
                                           ReportingWindow window) {
        var internalBatch = imports.find(organizationId, internalBatchId)
                .orElseThrow(() -> new ReconciliationFailure(ReconciliationFailure.Code.BATCH_NOT_FOUND));
        var providerBatch = imports.find(organizationId, providerBatchId)
                .orElseThrow(() -> new ReconciliationFailure(ReconciliationFailure.Code.BATCH_NOT_FOUND));
        if (internalBatch.sourceType() != SourceType.INTERNAL || providerBatch.sourceType() != SourceType.PROVIDER) {
            throw new ReconciliationFailure(ReconciliationFailure.Code.WRONG_BATCH_TYPE);
        }
        var key = new RunIdentity(organizationId, internalBatchId, providerBatchId, window, RuleVersion.V1);
        var existing = transactions.find(key);
        if (existing.isPresent()) {
            return new ReconciliationViews.Outcome(existing.orElseThrow(), false);
        }

        var internalRows = internal.inWindow(organizationId, internalBatchId, window.start(), window.end()).stream()
                .map(row -> new SourceRecord<>(row.id(), row.rowNumber(), row.value())).toList();
        var providerRows = provider.inWindow(organizationId, providerBatchId, window.start(), window.end()).stream()
                .map(row -> new SourceRecord<>(row.id(), row.rowNumber(), row.value())).toList();
        var output = engine.reconcile(new ReconciliationInput(window, internalRows, providerRows));
        return transactions.persist(key, output);
    }

    public ReconciliationViews.Run get(UUID organizationId, UUID id) {
        return transactions.get(organizationId, id);
    }

    public DiscoveryPage<ReconciliationViews.RunItem> list(UUID organization, PageRequest page) {
        return transactions.list(organization, page);
    }

    public Optional<ReconciliationViews.Finding> finding(UUID organization, UUID resultId) {
        return transactions.finding(organization, resultId);
    }

    public Map<UUID, String> references(UUID organization, List<UUID> resultIds) {
        return transactions.references(organization, resultIds);
    }

    public List<ReconciliationViews.ReportRow> reportRows(UUID organizationId, UUID id) {
        return transactions.reportRows(organizationId, id);
    }

    public ReconciliationViews.Page results(UUID organizationId, UUID id,
                                            ReconciliationCategory category, int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new IllegalArgumentException("Invalid page or page size");
        }
        return transactions.page(organizationId, id, category, page, size);
    }
}
