package com.settleguard.statements;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "provider_statement_rows")
class ProviderStatementRowEntity {
    @Id
    private UUID id;

    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    @Column(name = "batch_id", nullable = false)
    private UUID batchId;

    @Column(name = "source_type", nullable = false, length = 8, insertable = false, updatable = false)
    private String sourceType;

    @Column(name = "reference", nullable = false, length = 64)
    private String reference;

    @Column(name = "raw_reference", nullable = false, columnDefinition = "text")
    private String rawReference;

    @Column(name = "gross_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal grossAmount;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "provider_status", nullable = false, length = 16)
    private ProviderSettlement.Status providerStatus;

    @Column(name = "settled_at", nullable = false)
    private Instant settledAt;

    @Column(name = "source_row_number", nullable = false)
    private int sourceRowNumber;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "raw_fields", nullable = false, columnDefinition = "jsonb")
    private Map<String, String> rawFields;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private Instant createdAt;

    protected ProviderStatementRowEntity() {
    }

    ProviderStatementRowEntity(UUID organizationId, UUID batchId, ProviderSettlement value,
                    int sourceRowNumber, Map<String, String> rawFields) {
        this.id = UUID.randomUUID();
        this.organizationId = organizationId;
        this.batchId = batchId;
        this.reference = value.reference();
        this.rawReference = rawFields.get("reference");
        this.grossAmount = value.grossAmount();
        this.currency = value.currency();
        this.providerStatus = value.providerStatus();
        this.settledAt = value.settledAt();
        this.sourceRowNumber = sourceRowNumber;
        this.rawFields = Map.copyOf(rawFields);
    }
}
