package com.settleguard.statements;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Repository
public class ProviderSettlementReader {
    private final JdbcClient jdbc;

    ProviderSettlementReader(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<Row> inWindow(UUID organizationId, UUID batchId, Instant start, Instant end) {
        return jdbc.sql("""
                SELECT id, source_row_number, reference, gross_amount, currency, provider_status, settled_at
                FROM provider_statement_rows
                WHERE organization_id = :organizationId AND batch_id = :batchId
                    AND settled_at >= :start AND settled_at < :end
                ORDER BY source_row_number
                """)
                .param("organizationId", organizationId)
                .param("batchId", batchId)
                .param("start", start.atOffset(ZoneOffset.UTC))
                .param("end", end.atOffset(ZoneOffset.UTC))
                .query((rs, index) -> new Row(rs.getObject("id", UUID.class), rs.getInt("source_row_number"),
                        new ProviderSettlement(rs.getString("reference"), rs.getBigDecimal("gross_amount"),
                                rs.getString("currency"), ProviderSettlement.Status.valueOf(rs.getString("provider_status")),
                                rs.getObject("settled_at", OffsetDateTime.class).toInstant())))
                .list();
    }

    public record Row(UUID id, int rowNumber, ProviderSettlement value) {
    }
}
