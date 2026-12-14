package com.settleguard.imports;

import org.springframework.data.repository.Repository;

import java.util.Optional;
import java.util.UUID;

interface ImportBatchRepository extends Repository<ImportBatchEntity, UUID> {
    Optional<ImportBatchEntity> findByOrganizationIdAndId(UUID organizationId, UUID id);

    Optional<ImportBatchEntity> findByOrganizationIdAndSourceTypeAndFileSha256(
            UUID organizationId, SourceType sourceType, byte[] fileSha256);
}
