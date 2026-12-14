package com.settleguard.imports;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;

@Entity
@Table(name = "import_batches")
class ImportBatchEntity {
    @Id
    private UUID id;

    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "source_type", nullable = false, length = 8)
    private SourceType sourceType;

    @Column(name = "file_sha256", nullable = false)
    private byte[] fileSha256;

    @Column(name = "original_name", nullable = false, length = 255)
    private String originalName;

    @Column(name = "file_size", nullable = false)
    private int fileSize;

    @Column(name = "row_count", nullable = false)
    private int rowCount;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected ImportBatchEntity() {
    }

    ImportBatchView toView() {
        return new ImportBatchView(id, sourceType, originalName, HexFormat.of().formatHex(fileSha256),
                fileSize, rowCount, createdAt);
    }
}
