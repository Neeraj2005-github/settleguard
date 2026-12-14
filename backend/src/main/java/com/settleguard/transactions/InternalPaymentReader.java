package com.settleguard.transactions;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Repository
public class InternalPaymentReader {
    private final JdbcClient jdbc;

    InternalPaymentReader(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<Row> inWindow(UUID organizationId, UUID batchId, Instant start, Instant end) {
        return jdbc.sql("""
                SELECT id, source_row_number, reference, gross_amount, currency, payment_status, occurred_at
                FROM internal_transactions
                WHERE organization_id = :organizationId AND batch_id = :batchId
                    AND occurred_at >= :start AND occurred_at < :end
                ORDER BY source_row_number
                """)
                .param("organizationId", organizationId)
                .param("batchId", batchId)
                .param("start", start.atOffset(ZoneOffset.UTC))
                .param("end", end.atOffset(ZoneOffset.UTC))
                .query((rs, index) -> new Row(rs.getObject("id", UUID.class), rs.getInt("source_row_number"),
                        new InternalPayment(rs.getString("reference"), rs.getBigDecimal("gross_amount"),
                                rs.getString("currency"), InternalPayment.Status.valueOf(rs.getString("payment_status")),
                                rs.getObject("occurred_at", OffsetDateTime.class).toInstant())))
                .list();
    }

    public record Row(UUID id, int rowNumber, InternalPayment value) {
    }
}
