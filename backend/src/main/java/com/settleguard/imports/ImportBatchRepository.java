package com.settleguard.imports;

import org.springframework.data.repository.Repository;
import org.springframework.data.domain.Pageable;
import java.util.List;

import java.util.Optional;
import java.util.UUID;

interface ImportBatchRepository extends Repository<ImportBatchEntity, UUID> {
    long countByOrganizationId(UUID organization);
    long countByOrganizationIdAndSourceType(UUID organization, SourceType type);
    List<ImportBatchEntity> findByOrganizationIdOrderByCreatedAtDescIdDesc(UUID organization, Pageable page);
    List<ImportBatchEntity> findByOrganizationIdAndSourceTypeOrderByCreatedAtDescIdDesc(
            UUID organization, SourceType type, Pageable page);

    Optional<ImportBatchEntity> findByOrganizationIdAndId(UUID organizationId, UUID id);

    Optional<ImportBatchEntity> findByOrganizationIdAndSourceTypeAndFileSha256(
            UUID organizationId, SourceType sourceType, byte[] fileSha256);
}
