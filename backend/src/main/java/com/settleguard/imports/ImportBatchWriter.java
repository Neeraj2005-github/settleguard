package com.settleguard.imports;

import com.settleguard.statements.ProviderSettlement;
import com.settleguard.statements.ProviderStatementRowStore;
import com.settleguard.transactions.InternalPayment;
import com.settleguard.transactions.InternalTransactionStore;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiConsumer;

@Service
class ImportBatchWriter {
    private final ImportBatchClaim claim;
    private final ImportBatchRepository batches;
    private final InternalTransactionStore internal;
    private final ProviderStatementRowStore provider;

    ImportBatchWriter(ImportBatchClaim claim, ImportBatchRepository batches,
                      InternalTransactionStore internal, ProviderStatementRowStore provider) {
        this.claim = claim;
        this.batches = batches;
        this.internal = internal;
        this.provider = provider;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ImportService.Outcome writeInternal(UUID organizationId, ValidatedImport<InternalPayment> csv) {
        return write(organizationId, csv, (batchId, row) -> internal.insert(
                organizationId, batchId, row.value(), row.source().rowNumber(), row.source().rawFields()));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ImportService.Outcome writeProvider(UUID organizationId, ValidatedImport<ProviderSettlement> csv) {
        return write(organizationId, csv, (batchId, row) -> provider.insert(
                organizationId, batchId, row.value(), row.source().rowNumber(), row.source().rawFields()));
    }

    @Transactional(readOnly = true)
    public Optional<ImportBatchView> find(UUID organizationId, UUID id) {
        return batches.findByOrganizationIdAndId(organizationId, id).map(ImportBatchEntity::toView);
    }

    private <R> ImportService.Outcome write(UUID organizationId, ValidatedImport<R> csv,
                                           BiConsumer<UUID, ValidatedImport.Row<R>> insertRow) {
        claim.requireDemoOrganization(organizationId);
        byte[] digest = HexFormat.of().parseHex(csv.metadata().fileSha256());
        var inserted = claim.insert(organizationId, csv.metadata(), digest);
        if (inserted.isPresent()) {
            UUID batchId = inserted.orElseThrow();
            for (var row : csv.rows()) {
                insertRow.accept(batchId, row);
            }
            var batch = batches.findByOrganizationIdAndId(organizationId, batchId).orElseThrow();
            return new ImportService.Outcome(batch.toView(), true);
        }
        // After the conflicting INSERT returns, this statement gets a fresh READ COMMITTED snapshot.
        var batch = batches.findByOrganizationIdAndSourceTypeAndFileSha256(
                organizationId, csv.metadata().sourceType(), digest).orElseThrow();
        return new ImportService.Outcome(batch.toView(), false);
    }
}
