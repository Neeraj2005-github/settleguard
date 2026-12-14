package com.settleguard.imports;

import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.util.Optional;
import java.util.UUID;

@Service
public class ImportService {
    private final CsvImportParser parser = new CsvImportParser();
    private final ImportBatchWriter writer;

    ImportService(ImportBatchWriter writer) {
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

    public record Outcome(ImportBatchView batch, boolean created) {
    }
}
