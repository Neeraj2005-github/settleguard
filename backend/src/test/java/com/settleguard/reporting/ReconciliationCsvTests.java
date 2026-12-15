package com.settleguard.reporting;

import com.settleguard.reconciliation.ReconciliationViews.ReportRow;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReconciliationCsvTests {
    static final String HEADER = "ordinal,reference,category,rule_code,expected_amount,actual_amount,amount_delta,expected_status,actual_status";
    static final CSVFormat DOWNLOAD = CSVFormat.RFC4180.builder().setHeader().setSkipHeaderRecord(true).get();

    @Test
    void writesExactHeaderAndAmountsInSuppliedOrdinalOrder() {
        var first = new ReportRow(1, "PAY101", "MATCHED", "EXACT_AGREEMENT",
                new BigDecimal("1E+3"), new BigDecimal("1000"), BigDecimal.ZERO, "SETTLED", "SETTLED");
        var second = new ReportRow(2, "PAY102", "AMOUNT_MISMATCH", "GROSS_AMOUNT_DIFFERS",
                new BigDecimal("2500"), new BigDecimal("2400.0"), new BigDecimal("-100"), "SETTLED", "SETTLED");
        assertEquals(HEADER + "\r\n"
                + "1,PAY101,MATCHED,EXACT_AGREEMENT,1000.00,1000.00,0.00,SETTLED,SETTLED\r\n"
                + "2,PAY102,AMOUNT_MISMATCH,GROSS_AMOUNT_DIFFERS,2500.00,2400.00,-100.00,SETTLED,SETTLED\r\n",
                serialize(first, second));
    }

    @Test
    void representsMissingDuplicateAndAmbiguousEvidenceWithEmptyPairCells() {
        assertEquals(HEADER + "\r\n"
                + "1,PAY103,MISSING_EXTERNAL,NO_PROVIDER_IN_WINDOW,,,,,\r\n"
                + "2,PAY104,DUPLICATE_REFERENCE,DUPLICATE_EXTERNAL_REFERENCE,,,,,\r\n"
                + "3,PAY105,AMBIGUOUS,MULTIPLE_CANDIDATES_BOTH,,,,,\r\n", serialize(
                nonPair(1, "PAY103", "MISSING_EXTERNAL", "NO_PROVIDER_IN_WINDOW"),
                nonPair(2, "PAY104", "DUPLICATE_REFERENCE", "DUPLICATE_EXTERNAL_REFERENCE"),
                nonPair(3, "PAY105", "AMBIGUOUS", "MULTIPLE_CANDIDATES_BOTH")));
        assertEquals(HEADER + "\r\n", serialize());
    }

    @Test
    void preservesOrdinaryUtf8TextWithCommasQuotesAndEmbeddedNewlines() throws IOException {
        String safe = "Référence, \"quoted\"\ncontinued";
        String csv = serialize(nonPair(1, safe, "MISSING_EXTERNAL", "NO_PROVIDER_IN_WINDOW"));
        assertTrue(csv.contains("\"Référence, \"\"quoted\"\"\ncontinued\""));
        assertEquals(safe, onlyRow(csv).get("reference"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"=1+2", "+1+2", "-1+2", "@SUM(1)", "  =1", "\u00a0+1", "\tplain",
            " \rplain", "\nplain", "\u0001=1", "\ufeff=1", "＝1", "＋1", "－1", "＠SUM(1)"})
    void protectsDangerousTextPrefixes(String text) throws IOException {
        assertEquals("'" + text,
                onlyRow(serialize(nonPair(1, text, "MISSING_EXTERNAL", "NO_PROVIDER_IN_WINDOW"))).get("reference"));
    }

    @Test
    void neutralizationAndQuotingKeepOneCellAndDoNotChangeNegativeNumbers() throws IOException {
        String text = "=SUM(\"1\",\"2\")";
        var report = new ReportRow(1, text, "+category", "-rule", new BigDecimal("101.00"),
                new BigDecimal("1.00"), new BigDecimal("-100.00"), "@expected", "\nactual");
        var parsed = onlyRow(serialize(report));
        assertEquals(9, parsed.size());
        assertEquals("'" + text, parsed.get("reference"));
        assertEquals("'+category", parsed.get("category"));
        assertEquals("'-rule", parsed.get("rule_code"));
        assertEquals("'@expected", parsed.get("expected_status"));
        assertEquals("'\nactual", parsed.get("actual_status"));
        assertEquals("-100.00", parsed.get("amount_delta"));
    }

    @Test
    void filenameIsDerivedOnlyFromCanonicalUuid() {
        assertEquals("reconciliation-bcda648e-db41-46a1-ae61-ed1d4b86f101.csv",
                ReportingController.filename(UUID.fromString("BCDA648E-DB41-46A1-AE61-ED1D4B86F101")));
    }

    private static ReportRow nonPair(int ordinal, String reference, String category, String rule) {
        return new ReportRow(ordinal, reference, category, rule, null, null, null, null, null);
    }

    private static String serialize(ReportRow... rows) {
        return new String(ReconciliationCsv.write(List.of(rows)), StandardCharsets.UTF_8);
    }

    private static CSVRecord onlyRow(String csv) throws IOException {
        try (var parser = CSVParser.parse(csv, DOWNLOAD)) {
            var records = parser.getRecords();
            assertEquals(1, records.size());
            return records.getFirst();
        }
    }
}
