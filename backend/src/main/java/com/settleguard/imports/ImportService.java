package com.settleguard.imports;

import com.settleguard.common.DiscoveryPage;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;

import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.util.Optional;
import java.util.UUID;

@Service
public class ImportService {
    private final CsvImportParser parser = new CsvImportParser();
    private final ImportBatchWriter writer;

    private final ImportBatchRepository batches;

    ImportService(ImportBatchWriter writer, ImportBatchRepository batches) {
        this.batches = batches;
        this.writer = writer;
    }

    /** The adapter supplies the organization from trusted request context and owns the stream. */
    public Outcome upload(UUID organizationId, SourceType sourceType, InputStream input, String originalName)
            throws IOException {
        return switch (sourceType) {
            case INTERNAL -> writer.writeInternal(organizationId, parser.parseInternal(input, originalName));
            case PROVIDER -> writer.writeProvider(organizationId, parser.parseProvider(input, originalName));
        };
    }

    public Optional<ImportBatchView> find(UUID organizationId, UUID id) {
        return writer.find(organizationId, id);
    }

    @Transactional(readOnly = true)
    public DiscoveryPage<ImportBatchView> list(UUID organization, SourceType type, PageRequest page) {
        long count = type == null ? batches.countByOrganizationId(organization)
                : batches.countByOrganizationIdAndSourceType(organization, type);
        return DiscoveryPage.read(page, count, () -> {
            var rows = type == null ? batches.findByOrganizationIdOrderByCreatedAtDescIdDesc(organization, page)
                    : batches.findByOrganizationIdAndSourceTypeOrderByCreatedAtDescIdDesc(organization, type, page);
            return rows.stream().map(ImportBatchEntity::toView).toList();
        });
    }

    public record Outcome(ImportBatchView batch, boolean created) {
    }
}
