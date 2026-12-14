package com.settleguard.imports;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
class ImportBatchClaim {
    private final JdbcClient jdbc;

    ImportBatchClaim(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    UUID requireDemoOrganization(UUID organizationId) {
        return jdbc.sql("SELECT id FROM organizations WHERE id = :id AND slug = 'demo'")
                .param("id", organizationId)
                .query(UUID.class)
                .optional()
                .orElseThrow(() -> new IllegalStateException("Demo organization is unavailable"));
    }

    Optional<UUID> insert(UUID organizationId, ValidatedImport.Metadata metadata, byte[] digest) {
        return jdbc.sql("""
                INSERT INTO import_batches (id, organization_id, source_type, file_sha256,
                                            original_name, file_size, row_count)
                VALUES (:id, :organizationId, :sourceType, :digest, :name, :size, :count)
                ON CONFLICT ON CONSTRAINT uq_import_batches_fingerprint DO NOTHING
                RETURNING id
                """)
                .param("id", UUID.randomUUID())
                .param("organizationId", organizationId)
                .param("sourceType", metadata.sourceType().name())
                .param("digest", digest)
                .param("name", metadata.originalName())
                .param("size", metadata.fileSize())
                .param("count", metadata.rowCount())
                .query(UUID.class)
                .optional();
    }
}
