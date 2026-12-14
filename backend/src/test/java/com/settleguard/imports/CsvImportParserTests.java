package com.settleguard.imports;

import com.settleguard.statements.ProviderSettlement;
import com.settleguard.transactions.InternalPayment;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CsvImportParserTests {
    private static final String INTERNAL = "reference,gross_amount,currency,payment_status,occurred_at";
    private static final String PROVIDER = "reference,gross_amount,currency,provider_status,settled_at";
    private static final String TIME = "2026-12-14T00:00:00Z";
    private static final String ROW = "PAY101,1000.00,INR,CAPTURED," + TIME;

    private final CsvImportParser parser = new CsvImportParser();

    @Test
    void normalizesInternalFieldsAndRetainsDecodedSourceValues() throws IOException {
        String csv = INTERNAL + "\r\n\" \tpay-1_2 \",\"001.2\",\"INR\",\"CAPTURED\","
                + "\"2026-12-14T05:30:00.123456+05:30\"";
        var result = internal(csv);
        var row = result.rows().getFirst();

        assertEquals(new InternalPayment("PAY-1_2", new BigDecimal("1.20"), "INR",
                InternalPayment.Status.CAPTURED, Instant.parse("2026-12-14T00:00:00.123456Z")), row.value());
        assertEquals(2, row.source().rowNumber());
        assertEquals(" \tpay-1_2 ", row.source().rawFields().get("reference"));
        assertEquals("001.2", row.source().rawFields().get("gross_amount"));
        assertEquals("2026-12-14T05:30:00.123456+05:30", row.source().rawFields().get("occurred_at"));
        assertEquals(SourceType.INTERNAL, result.metadata().sourceType());
        assertEquals(bytes(csv).length, result.metadata().fileSize());
        assertEquals(1, result.metadata().rowCount());
        assertThrows(UnsupportedOperationException.class, () -> result.rows().clear());
        assertThrows(UnsupportedOperationException.class, () -> row.source().rawFields().clear());
    }

    @Test
    void parsesBothDemoFixturesAndKeepsEveryDuplicate() throws IOException {
        try (var internalFile = fixture("internal-payments.csv");
             var providerFile = fixture("provider-settlements.csv")) {
            var internal = parser.parseInternal(internalFile, "internal-payments.csv");
            var provider = parser.parseProvider(providerFile, "provider-settlements.csv");
            assertEquals(SourceType.PROVIDER, provider.metadata().sourceType());
            assertEquals(4, internal.metadata().rowCount());
            assertEquals(4, provider.metadata().rowCount());
            assertEquals(List.of("PAY101", "PAY102", "PAY103", "PAY104"),
                    internal.rows().stream().map(row -> row.value().reference()).toList());
            assertEquals(List.of("PAY101", "PAY102", "PAY104", "PAY104"),
                    provider.rows().stream().map(row -> row.value().reference()).toList());
            assertEquals(List.of("1000.00", "2500.00", "800.00", "1200.00"),
                    internal.rows().stream().map(row -> row.value().grossAmount().toPlainString()).toList());
            assertEquals(List.of("1000.00", "2400.00", "1200.00", "1200.00"),
                    provider.rows().stream().map(row -> row.value().grossAmount().toPlainString()).toList());
            assertEquals(List.of(2, 3, 4, 5), internal.rows().stream().map(row -> row.source().rowNumber()).toList());
            assertEquals(List.of(2, 3, 4, 5), provider.rows().stream().map(row -> row.source().rowNumber()).toList());
            for (var row : provider.rows()) {
                assertEquals(ProviderSettlement.Status.SETTLED, row.value().providerStatus());
                assertEquals(Instant.parse(TIME), row.value().settledAt());
            }
        }
    }

    @Test
    void acceptsRemainingApprovedStatusesAndKeepsRepeatedInternalReferences() throws IOException {
        var internal = internal(INTERNAL + "\nA,0,INR,FAILED," + TIME + "\na,1,INR,PENDING," + TIME);
        assertEquals(List.of("A", "A"), internal.rows().stream().map(row -> row.value().reference()).toList());
        assertEquals(List.of(InternalPayment.Status.FAILED, InternalPayment.Status.PENDING),
                internal.rows().stream().map(row -> row.value().paymentStatus()).toList());
        var provider = provider(PROVIDER + "\nA,0,INR,REJECTED," + TIME + "\na,1,INR,PENDING," + TIME);
        assertEquals(List.of(ProviderSettlement.Status.REJECTED, ProviderSettlement.Status.PENDING),
                provider.rows().stream().map(row -> row.value().providerStatus()).toList());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            PROVIDER, "reference,gross_amount,currency,payment_status,payment_status",
            "gross_amount,reference,currency,payment_status,occurred_at",
            "Reference,gross_amount,currency,payment_status,occurred_at",
            "reference,gross_amount,currency,payment_status",
            INTERNAL + ",extra", "reference;gross_amount;currency;payment_status;occurred_at"
    })
    void rejectsIncorrectDuplicateOrUnsupportedHeaders(String header) {
        assertDetail(header + "\n" + ROW, "INVALID_HEADER", 1, null);
    }

    @ParameterizedTest
    @MethodSource("invalidRows")
    void rejectsInvalidFields(String record, String code, String field) {
        assertDetail(INTERNAL + "\n" + record, code, 2, field);
    }

    private static Stream<Arguments> invalidRows() {
        return Stream.of(
                Arguments.of(",1,INR,CAPTURED," + TIME, "REQUIRED_FIELD", "reference"),
                Arguments.of("A,1,INR,CAPTURED,", "REQUIRED_FIELD", "occurred_at"),
                Arguments.of("é,1,INR,CAPTURED," + TIME, "INVALID_REFERENCE", "reference"),
                Arguments.of("A".repeat(65) + ",1,INR,CAPTURED," + TIME, "INVALID_REFERENCE", "reference"),
                Arguments.of("A,-1,INR,CAPTURED," + TIME, "INVALID_AMOUNT", "gross_amount"),
                Arguments.of("A,1e2,INR,CAPTURED," + TIME, "INVALID_AMOUNT", "gross_amount"),
                Arguments.of("A, 1,INR,CAPTURED," + TIME, "INVALID_AMOUNT", "gross_amount"),
                Arguments.of("A,1.001,INR,CAPTURED," + TIME, "INVALID_AMOUNT", "gross_amount"),
                Arguments.of("A,100000000000000000,INR,CAPTURED," + TIME, "INVALID_AMOUNT", "gross_amount"),
                Arguments.of("A,1,USD,CAPTURED," + TIME, "INVALID_CURRENCY", "currency"),
                Arguments.of("A,1,inr,CAPTURED," + TIME, "INVALID_CURRENCY", "currency"),
                Arguments.of("A,1,INR,SETTLED," + TIME, "INVALID_STATUS", "payment_status"),
                Arguments.of("A,1,INR,captured," + TIME, "INVALID_STATUS", "payment_status"),
                Arguments.of("A,1,INR,CAPTURED,2026-02-29T00:00:00Z", "INVALID_TIMESTAMP", "occurred_at"),
                Arguments.of("A,1,INR,CAPTURED,2026-12-14T00:00:00", "INVALID_TIMESTAMP", "occurred_at"),
                Arguments.of("A,1,INR,CAPTURED,2026-12-14T00:00:60Z", "INVALID_TIMESTAMP", "occurred_at"),
                Arguments.of("A,1,INR,CAPTURED,2026-12-14T00:00:00.1234567Z", "INVALID_TIMESTAMP", "occurred_at"),
                Arguments.of("A,1,INR,CAPTURED,2026-12-14T00:00:00+19:00", "INVALID_TIMESTAMP", "occurred_at"),
                Arguments.of("A,1,INR,CAPTURED,0001-01-01T00:00:00+01:00", "INVALID_TIMESTAMP", "occurred_at"),
                Arguments.of("A,1,INR,CAPTURED,9999-12-31T23:00:00-01:00", "INVALID_TIMESTAMP", "occurred_at"),
                Arguments.of("A,1,INR,CAPTURED,0000-12-31T23:00:00-01:00", "INVALID_TIMESTAMP", "occurred_at"));
    }

    @Test
    void enforcesProviderSpecificStatusAndTimestampFields() {
        var e = assertThrows(ImportValidationException.class,
                () -> provider(PROVIDER + "\nA,1,INR,CAPTURED,invalid"));
        assertEquals(List.of("provider_status", "settled_at"),
                e.errors().stream().map(ImportValidationException.Error::field).toList());
        assertEquals(List.of("INVALID_STATUS", "INVALID_TIMESTAMP"),
                e.errors().stream().map(ImportValidationException.Error::code).toList());
    }

    @Test
    void acceptsMaximumPrecisionAndUtcYearBounds() throws IOException {
        var result = internal(INTERNAL + "\nA,99999999999999999.99,INR,CAPTURED,0001-01-01T00:00:00Z"
                + "\nB,0,INR,CAPTURED,9999-12-31T23:59:59.999999Z");
        assertEquals(new BigDecimal("99999999999999999.99"), result.rows().getFirst().value().grossAmount());
        assertEquals(new BigDecimal("0.00"), result.rows().getLast().value().grossAmount());
        assertEquals(Instant.parse("9999-12-31T23:59:59.999999Z"), result.rows().getLast().value().occurredAt());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "\uFEFF"})
    void rejectsEmptyFile(String csv) {
        assertDetail(csv, "EMPTY_FILE", null, null);
    }

    @Test
    void rejectsHeaderOnlyBlankRecordsAndWrongColumnCounts() {
        assertDetail(INTERNAL + "\n", "NO_DATA_ROWS", null, null);
        assertDetail(INTERNAL + "\n" + ROW + "\n\n" + ROW, "BLANK_RECORD", 3, null);
        assertDetail(INTERNAL + "\nA,1,INR,CAPTURED", "COLUMN_COUNT", 2, null);
        assertDetail(INTERNAL + "\n" + ROW + ",", "COLUMN_COUNT", 2, null);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "\"A,1,INR,CAPTURED," + TIME, "A\"B,1,INR,CAPTURED," + TIME,
            "\"A\" ,1,INR,CAPTURED," + TIME, "\"A\nB\",1,INR,CAPTURED," + TIME,
            "\"A\r\nB\",1,INR,CAPTURED," + TIME, "A,1,INR,CAPTURED," + TIME + "\r"
    })
    void rejectsMalformedQuotesMultilineFieldsAndBareCr(String row) {
        assertDetail(INTERNAL + "\n" + row, "MALFORMED_CSV", 2, null);
    }

    @Test
    void decodesQuotedCommaAndEscapedQuoteAsOneField() {
        assertDetail(INTERNAL + "\n\"A,B\",1,INR,CAPTURED," + TIME, "INVALID_REFERENCE", 2, "reference");
        assertDetail(INTERNAL + "\n\"A\"\"B\",1,INR,CAPTURED," + TIME, "INVALID_REFERENCE", 2, "reference");
    }

    @Test
    void rejectsMalformedUtf8AndAcceptsOnlyOneLeadingBom() throws IOException {
        var bad = new byte[] {(byte) 0xC3, 0x28};
        var e = assertThrows(ImportValidationException.class,
                () -> parser.parseInternal(new ByteArrayInputStream(bad), "test.csv"));
        assertEquals("INVALID_UTF8", e.errors().getFirst().code());
        assertEquals(1, internal("\uFEFF" + INTERNAL + "\n" + ROW).rows().size());
        assertDetail("\uFEFF\uFEFF" + INTERNAL + "\n" + ROW, "INVALID_HEADER", 1, null);
    }

    @Test
    void readsOnlyOneBytePastTheLimitAndAcceptsTheExactLimit() throws IOException {
        String minimal = INTERNAL + "\n" + ROW;
        String exact = INTERNAL + "\n"
                + " ".repeat(CsvImportParser.MAX_FILE_BYTES - bytes(minimal).length) + ROW;
        assertEquals(CsvImportParser.MAX_FILE_BYTES, internal(exact).metadata().fileSize());
        var tooLarge = new ByteArrayInputStream(bytes(exact + "+++"));
        var e = assertThrows(ImportValidationException.class, () -> parser.parseInternal(tooLarge, "test.csv"));
        assertEquals(ImportValidationException.Code.FILE_TOO_LARGE, e.code());
        assertEquals(2, tooLarge.available());
    }

    @Test
    void acceptsTenThousandDataRecordsAndRejectsTheNextRecord() throws IOException {
        String exact = INTERNAL + "\n" + (ROW + "\n").repeat(10_000);
        var result = internal(exact);
        assertEquals(10_000, result.metadata().rowCount());
        assertEquals(10_001, result.rows().getLast().source().rowNumber());
        assertDetail(exact + ROW, "TOO_MANY_ROWS", 10_002, null);
    }

    @Test
    void fingerprintsExactBytesIndependentlyOfFilenameAndNormalization() throws Exception {
        String csv = INTERNAL + "\n" + ROW + "\n";
        String expected = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes(csv)));
        var first = parser.parseInternal(stream(csv), "C:\\local\\source.csv");
        var second = parser.parseInternal(stream(csv), "/tmp/\u0007renamed.csv");
        assertEquals(expected, first.metadata().fileSha256());
        assertEquals(expected, second.metadata().fileSha256());
        assertEquals("source.csv", first.metadata().originalName());
        assertEquals("renamed.csv", second.metadata().originalName());
        for (String equivalent : List.of("\uFEFF" + csv, csv.replace("\n", "\r\n"), csv.replace("PAY101", "pay101"))) {
            var changed = internal(equivalent);
            assertNotEquals(expected, changed.metadata().fileSha256());
            assertEquals(first.rows().getFirst().value(), changed.rows().getFirst().value());
        }
        assertEquals("upload.csv", parser.parseInternal(stream(csv), "../").metadata().originalName());
        assertEquals("a".repeat(255), parser.parseInternal(stream(csv), "a".repeat(256)).metadata().originalName());
    }

    @Test
    void rejectsWholeFileAndCapsSafeErrorsInRecordAndColumnOrder() {
        String invalid = "A,secret-value,USD,CAPTURED," + TIME;
        String csv = INTERNAL + "\n" + ROW + "\n" + (invalid + "\n").repeat(30);
        var e = assertThrows(ImportValidationException.class, () -> internal(csv));
        assertEquals(ImportValidationException.Code.INVALID_CSV, e.code());
        assertEquals(20, e.errors().size());
        assertEquals(3, e.errors().getFirst().row());
        assertEquals("gross_amount", e.errors().getFirst().field());
        assertEquals("currency", e.errors().get(1).field());
        assertEquals(12, e.errors().getLast().row());
        assertFalse(e.toString().contains("secret-value"));
        assertTrue(e.errors().stream().noneMatch(error -> error.toString().contains("secret-value")));
    }

    @Test
    void propagatesStreamFailuresWithoutCallingThemBadCsv() {
        var broken = new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("Test read failure");
            }
        };
        assertThrows(IOException.class, () -> parser.parseInternal(broken, "test.csv"));
    }

    private ValidatedImport<InternalPayment> internal(String csv) throws IOException {
        return parser.parseInternal(stream(csv), "internal.csv");
    }

    private ValidatedImport<ProviderSettlement> provider(String csv) throws IOException {
        return parser.parseProvider(stream(csv), "provider.csv");
    }

    private void assertDetail(String csv, String code, Integer row, String field) {
        var e = assertThrows(ImportValidationException.class, () -> internal(csv));
        assertEquals(ImportValidationException.Code.INVALID_CSV, e.code());
        assertEquals(code, e.errors().getFirst().code());
        assertEquals(row, e.errors().getFirst().row());
        assertEquals(field, e.errors().getFirst().field());
    }

    private static byte[] bytes(String csv) {
        return csv.getBytes(StandardCharsets.UTF_8);
    }

    private static ByteArrayInputStream stream(String csv) {
        return new ByteArrayInputStream(bytes(csv));
    }

    private static InputStream fixture(String filename) {
        return Objects.requireNonNull(CsvImportParserTests.class.getResourceAsStream("/imports/" + filename));
    }
}
