package com.settleguard.imports;

import com.settleguard.imports.ImportValidationException.Code;
import com.settleguard.imports.ImportValidationException.Error;
import com.settleguard.statements.ProviderSettlement;
import com.settleguard.transactions.InternalPayment;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

import org.apache.commons.csv.CSVException;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;

public final class CsvImportParser {
    public static final int MAX_FILE_BYTES = 5 * 1024 * 1024;
    public static final int MAX_DATA_ROWS = 10_000;
    private static final int MAX_ERRORS = 20;
    private static final CSVFormat CSV = CSVFormat.RFC4180;
    private static final Pattern REFERENCE = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_-]{0,63}");
    private static final Pattern AMOUNT = Pattern.compile("[0-9]{1,17}(?:\\.[0-9]{1,2})?");
    private static final Pattern TIMESTAMP = Pattern.compile(
            "[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}"
                    + "(?:\\.[0-9]{1,6})?(?:Z|[+-][0-9]{2}:[0-9]{2})");

    /** Reads the stream from its current position. The caller owns and closes the stream. */
    public ValidatedImport<InternalPayment> parseInternal(InputStream input, String originalName) throws IOException {
        return parse(input, originalName, SourceType.INTERNAL, InternalPayment.Status.class, InternalPayment::new);
    }

    /** Reads the stream from its current position. The caller owns and closes the stream. */
    public ValidatedImport<ProviderSettlement> parseProvider(InputStream input, String originalName) throws IOException {
        return parse(input, originalName, SourceType.PROVIDER, ProviderSettlement.Status.class, ProviderSettlement::new);
    }

    private <S extends Enum<S>, R> ValidatedImport<R> parse(
            InputStream input, String originalName, SourceType type, Class<S> statusType, RowFactory<S, R> factory)
            throws IOException {
        byte[] bytes = Objects.requireNonNull(input, "input").readNBytes(MAX_FILE_BYTES + 1);
        if (bytes.length > MAX_FILE_BYTES) {
            throw rejection(Code.FILE_TOO_LARGE, "FILE_TOO_LARGE", null, "CSV must be at most 5 MiB.");
        }
        String fingerprint = sha256(bytes);
        String text = decode(bytes);
        int offset = text.startsWith("\uFEFF") ? 1 : 0;
        if (offset == text.length()) {
            throw rejection(Code.INVALID_CSV, "EMPTY_FILE", null, "CSV must contain a header and data rows.");
        }

        var errors = new ArrayList<Error>();
        var rows = new ArrayList<ValidatedImport.Row<R>>();
        int row = 0;
        while (offset < text.length() && errors.size() < MAX_ERRORS) {
            row++;
            if (row > MAX_DATA_ROWS + 1) {
                addError(errors, "TOO_MANY_ROWS", row, null, "CSV must contain at most 10,000 data records.");
                break;
            }

            int newline = text.indexOf('\n', offset);
            int end = newline < 0 ? text.length() : newline;
            if (newline >= 0 && end > offset && text.charAt(end - 1) == '\r') {
                end--;
            }
            String line = text.substring(offset, end);
            offset = newline < 0 ? text.length() : newline + 1;

            if (line.isBlank() && line.indexOf('\r') < 0) {
                addError(errors, row == 1 ? "INVALID_HEADER" : "BLANK_RECORD", row, null,
                        row == 1 ? "CSV must start with the expected header." : "Blank CSV records are not allowed.");
                if (row == 1) {
                    break;
                }
                continue;
            }

            int columns = strictColumnCount(line);
            if (columns < 0) {
                addError(errors, "MALFORMED_CSV", row, null,
                        "Invalid CSV quotes or record ending. Multiline fields are not allowed.");
                break;
            }
            if (columns != type.header().size()) {
                addError(errors, row == 1 ? "INVALID_HEADER" : "COLUMN_COUNT", row, null,
                        "CSV record must contain exactly five columns.");
                if (row == 1) {
                    break;
                }
                continue;
            }

            List<String> fields;
            try (CSVParser parser = CSVParser.parse(line, CSV)) {
                fields = parser.getRecords().getFirst().toList();
            } catch (CSVException e) {
                addError(errors, "MALFORMED_CSV", row, null, "Invalid CSV record.");
                break;
            }

            if (row == 1) {
                if (!fields.equals(type.header())) {
                    addError(errors, "INVALID_HEADER", row, null, "CSV header names and order must match the source type.");
                    break;
                }
            } else {
                validateRow(type, statusType, factory, fields, row, rows, errors);
            }
        }

        if (row == 1 && errors.isEmpty()) {
            addError(errors, "NO_DATA_ROWS", null, null, "CSV must contain at least one data record.");
        }
        if (!errors.isEmpty()) {
            throw new ImportValidationException(Code.INVALID_CSV, errors);
        }
        var metadata = new ValidatedImport.Metadata(type, safeFilename(originalName), fingerprint,
                bytes.length, rows.size());
        return new ValidatedImport<>(metadata, rows);
    }

    private static <S extends Enum<S>, R> void validateRow(
            SourceType type, Class<S> statusType, RowFactory<S, R> factory, List<String> fields, int row,
            List<ValidatedImport.Row<R>> rows, List<Error> errors) {
        var raw = new LinkedHashMap<String, String>();
        for (int i = 0; i < fields.size(); i++) {
            String name = type.header().get(i);
            raw.put(name, fields.get(i));
        }

        int previousErrors = errors.size();
        String reference = trimReference(fields.get(0));
        String amount = fields.get(1);
        String currency = fields.get(2);
        S status = readStatus(statusType, fields.get(3));
        Instant timestamp = readTimestamp(fields.get(4));

        validateField(errors, row, type.header().get(0), fields.get(0), REFERENCE.matcher(reference).matches(),
                "INVALID_REFERENCE", "Reference must contain 1–64 allowed ASCII characters.");
        validateField(errors, row, type.header().get(1), amount, AMOUNT.matcher(amount).matches(),
                "INVALID_AMOUNT", "Amount must have 1–17 integer digits and at most two fractional digits.");
        validateField(errors, row, type.header().get(2), currency, currency.equals("INR"),
                "INVALID_CURRENCY", "Currency must be INR.");
        validateField(errors, row, type.header().get(3), fields.get(3), status != null,
                "INVALID_STATUS", "Status is not allowed for this source type.");
        validateField(errors, row, type.header().get(4), fields.get(4), timestamp != null,
                "INVALID_TIMESTAMP", "Timestamp must be a valid offset datetime in the supported range.");

        if (errors.size() == previousErrors) {
            R value = factory.create(reference.toUpperCase(Locale.ROOT), new BigDecimal(amount).setScale(2),
                    currency, status, timestamp);
            rows.add(new ValidatedImport.Row<>(value, new SourceRow(row, raw)));
        }
    }

    private static void validateField(List<Error> errors, int row, String field, String value,
                                      boolean valid, String code, String reason) {
        if (value.isEmpty()) {
            addError(errors, "REQUIRED_FIELD", row, field, "Field is required.");
        } else if (!valid) {
            addError(errors, code, row, field, reason);
        }
    }

    // Commons CSV decodes fields. This scan rejects extensions to the wire grammar
    // and counts columns before allocating parsed fields.
    private static int strictColumnCount(String line) {
        int position = 0;
        int columns = 1;
        while (position < line.length()) {
            if (line.charAt(position) == '"') {
                position++;
                boolean closed = false;
                while (position < line.length()) {
                    char character = line.charAt(position++);
                    if (character == '\r') {
                        return -1;
                    }
                    if (character == '"') {
                        if (position < line.length() && line.charAt(position) == '"') {
                            position++;
                        } else {
                            closed = true;
                            break;
                        }
                    }
                }
                if (!closed || (position < line.length() && line.charAt(position) != ',')) {
                    return -1;
                }
            } else {
                while (position < line.length() && line.charAt(position) != ',') {
                    char character = line.charAt(position++);
                    if (character == '"' || character == '\r') {
                        return -1;
                    }
                }
            }
            if (position < line.length()) {
                position++;
                columns++;
            }
        }
        return columns;
    }

    private static String trimReference(String reference) {
        int start = 0;
        int end = reference.length();
        while (start < end && isReferencePadding(reference.charAt(start))) {
            start++;
        }
        while (end > start && isReferencePadding(reference.charAt(end - 1))) {
            end--;
        }
        return reference.substring(start, end);
    }

    private static boolean isReferencePadding(char character) {
        return character == ' ' || character == '\t';
    }

    private static <S extends Enum<S>> S readStatus(Class<S> statusType, String value) {
        for (S status : statusType.getEnumConstants()) {
            if (status.name().equals(value)) {
                return status;
            }
        }
        return null;
    }

    private static Instant readTimestamp(String value) {
        if (!TIMESTAMP.matcher(value).matches()) {
            return null;
        }
        try {
            OffsetDateTime timestamp = OffsetDateTime.parse(value);
            OffsetDateTime utc = timestamp.withOffsetSameInstant(ZoneOffset.UTC);
            if (!supportedYear(timestamp.getYear()) || !supportedYear(utc.getYear())) {
                return null;
            }
            return utc.toInstant();
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static boolean supportedYear(int year) {
        return year >= 1 && year <= 9999;
    }

    private static String decode(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            throw rejection(Code.INVALID_CSV, "INVALID_UTF8", null, "CSV must be valid UTF-8.");
        }
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }

    private static String safeFilename(String originalName) {
        if (originalName == null) {
            return "upload.csv";
        }
        int pathEnd = Math.max(originalName.lastIndexOf('/'), originalName.lastIndexOf('\\'));
        var safe = new StringBuilder();
        originalName.substring(pathEnd + 1).codePoints()
                .filter(c -> !Character.isISOControl(c) && !(c >= 0xD800 && c <= 0xDFFF))
                .limit(255)
                .forEach(safe::appendCodePoint);
        String name = safe.toString().strip();
        return name.isEmpty() || name.equals(".") || name.equals("..") ? "upload.csv" : name;
    }

    private static void addError(List<Error> errors, String code, Integer row, String field, String reason) {
        if (errors.size() < MAX_ERRORS) {
            errors.add(new Error(code, row, field, reason));
        }
    }

    private static ImportValidationException rejection(Code code, String detailCode, Integer row, String reason) {
        return new ImportValidationException(code, List.of(new Error(detailCode, row, null, reason)));
    }

    @FunctionalInterface
    private interface RowFactory<S, R> {
        R create(String reference, BigDecimal grossAmount, String currency, S status, Instant timestamp);
    }
}
