package com.settleguard.reporting;

import com.settleguard.reconciliation.ReconciliationViews.ReportRow;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.List;

final class ReconciliationCsv {
    private static final CSVFormat FORMAT = CSVFormat.RFC4180.builder()
            .setHeader("ordinal", "reference", "category", "rule_code", "expected_amount", "actual_amount",
                    "amount_delta", "expected_status", "actual_status")
            .get();

    private ReconciliationCsv() {
    }

    static byte[] write(List<ReportRow> rows) {
        var bytes = new ByteArrayOutputStream();
        try (var csv = new CSVPrinter(new OutputStreamWriter(bytes, StandardCharsets.UTF_8), FORMAT)) {
            for (var row : rows) {
                csv.printRecord(row.ordinal(), safeText(row.reference()), safeText(row.category()), safeText(row.ruleCode()),
                        money(row.expectedAmount()), money(row.actualAmount()), money(row.amountDelta()),
                        safeText(row.expectedStatus()), safeText(row.actualStatus()));
            }
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        return bytes.toByteArray();
    }

    private static String money(BigDecimal amount) {
        return amount == null ? null : amount.setScale(2, RoundingMode.UNNECESSARY).toPlainString();
    }

    private static String safeText(String value) {
        if (value == null) {
            return null;
        }
        for (int offset = 0; offset < value.length();) {
            int prefix = value.codePointAt(offset);
            if (Character.isISOControl(prefix) || Character.getType(prefix) == Character.FORMAT
                    || "=+-@＝＋－＠".indexOf(prefix) >= 0) {
                return "'" + value;
            }
            if (!Character.isWhitespace(prefix) && !Character.isSpaceChar(prefix)) {
                break;
            }
            offset += Character.charCount(prefix);
        }
        return value;
    }
}
