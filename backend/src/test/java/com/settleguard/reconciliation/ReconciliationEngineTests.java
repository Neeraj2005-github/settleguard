package com.settleguard.reconciliation;

import com.settleguard.imports.CsvImportParser;
import com.settleguard.imports.ValidatedImport;
import com.settleguard.reconciliation.ReconciliationInput.SourceRecord;
import com.settleguard.reconciliation.ReconciliationResult.Candidate;
import com.settleguard.reconciliation.ReconciliationResult.Mismatch;
import com.settleguard.statements.ProviderSettlement;
import com.settleguard.transactions.InternalPayment;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static com.settleguard.reconciliation.ReconciliationCategory.AMOUNT_MISMATCH;
import static com.settleguard.reconciliation.ReconciliationCategory.INVALID_RECORD;
import static com.settleguard.reconciliation.ReconciliationCategory.MATCHED;
import static com.settleguard.reconciliation.ReconciliationRule.DUPLICATE_EXTERNAL_REFERENCE;
import static com.settleguard.reconciliation.ReconciliationRule.EXACT_AGREEMENT;
import static com.settleguard.reconciliation.ReconciliationRule.GROSS_AMOUNT_DIFFERS;
import static com.settleguard.reconciliation.ReconciliationRule.NO_PROVIDER_IN_WINDOW;
import static com.settleguard.reconciliation.ReconciliationRule.STATUS_INCOMPATIBLE;
import static com.settleguard.statements.ProviderSettlement.Status.REJECTED;
import static com.settleguard.statements.ProviderSettlement.Status.SETTLED;
import static com.settleguard.transactions.InternalPayment.Status.CAPTURED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReconciliationEngineTests {
    private static final Instant START = Instant.parse("2026-12-14T00:00:00Z");
    private static final Instant END = Instant.parse("2026-12-15T00:00:00Z");
    private static final ReportingWindow WINDOW = new ReportingWindow(START, END);
    private final ReconciliationEngine engine = new ReconciliationEngine();

    @ParameterizedTest
    @CsvSource({"CAPTURED, SETTLED", "FAILED, REJECTED", "PENDING, PENDING"})
    void matchesCompatibleStatusesAndScaleEquivalentAmounts(InternalPayment.Status internalStatus,
                                                            ProviderSettlement.Status providerStatus) {
        var source = internal("PAY1", 2, "2500.000", internalStatus, START);
        var external = provider("PAY1", 2, "2500", providerStatus, START);
        var result = run(List.of(source), List.of(external)).results().getFirst();

        assertEquals(EXACT_AGREEMENT, result.rule());
        assertEquals(MATCHED, result.category());
        assertEquals(RuleVersion.V1, result.ruleVersion());
        assertEquals(List.of(candidate(source)), result.evidence().internalCandidates());
        assertEquals(List.of(candidate(external)), result.evidence().providerCandidates());
        assertEquals(new ReconciliationResult.Comparison(new BigDecimal("2500.00"), new BigDecimal("2500.00"),
                new BigDecimal("0.00"), internalStatus, providerStatus, providerStatus), result.evidence().comparison());
        assertTrue(result.evidence().mismatches().isEmpty());
        assertEquals(new BigDecimal("2500.000"), source.value().grossAmount());
        assertEquals(new BigDecimal("2500"), external.value().grossAmount());
    }

    @ParameterizedTest
    @CsvSource({"2600.0, 100.00", "2400.00, -100.00"})
    void calculatesSignedProviderMinusInternalDelta(String providerAmount, String delta) {
        var result = run(List.of(internal("PAY1", 2, "2500.00", CAPTURED, START)),
                List.of(provider("PAY1", 2, providerAmount, SETTLED, START))).results().getFirst();

        assertEquals(GROSS_AMOUNT_DIFFERS, result.rule());
        assertEquals(AMOUNT_MISMATCH, result.category());
        assertEquals(new BigDecimal("2500.00"), result.evidence().comparison().expectedAmount());
        assertEquals(new BigDecimal(providerAmount).setScale(2), result.evidence().comparison().actualAmount());
        assertEquals(new BigDecimal(delta), result.evidence().comparison().amountDelta());
        assertEquals(List.of(Mismatch.GROSS_AMOUNT), result.evidence().mismatches());
    }

    @Test
    void reportsStatusMismatchWhenAmountsAgree() {
        var result = run(List.of(internal("PAY1", 2, "2500.00", CAPTURED, START)),
                List.of(provider("PAY1", 2, "2500", REJECTED, START))).results().getFirst();
        var comparison = result.evidence().comparison();

        assertEquals(STATUS_INCOMPATIBLE, result.rule());
        assertEquals(CAPTURED, comparison.internalStatus());
        assertEquals(SETTLED, comparison.expectedStatus());
        assertEquals(REJECTED, comparison.actualStatus());
        assertEquals(new BigDecimal("0.00"), comparison.amountDelta());
        assertEquals(List.of(Mismatch.STATUS), result.evidence().mismatches());
    }

    @Test
    void amountMismatchWinsButStatusDifferenceRemainsInEvidence() {
        var result = run(List.of(internal("PAY1", 2, "2500", CAPTURED, START)),
                List.of(provider("PAY1", 2, "2400", REJECTED, START))).results().getFirst();

        assertEquals(GROSS_AMOUNT_DIFFERS, result.rule());
        assertEquals(new BigDecimal("-100.00"), result.evidence().comparison().amountDelta());
        assertEquals(REJECTED, result.evidence().comparison().actualStatus());
        assertEquals(SETTLED, result.evidence().comparison().expectedStatus());
        assertEquals(List.of(Mismatch.GROSS_AMOUNT, Mismatch.STATUS), result.evidence().mismatches());
    }

    @ParameterizedTest
    @CsvSource({
            "2, 2, MULTIPLE_CANDIDATES_BOTH, AMBIGUOUS",
            "3, 1, DUPLICATE_INTERNAL_REFERENCE, DUPLICATE_REFERENCE",
            "1, 3, DUPLICATE_EXTERNAL_REFERENCE, DUPLICATE_REFERENCE",
            "2, 0, DUPLICATE_INTERNAL_REFERENCE, DUPLICATE_REFERENCE",
            "0, 2, DUPLICATE_EXTERNAL_REFERENCE, DUPLICATE_REFERENCE",
            "0, 1, NO_INTERNAL_IN_WINDOW, MISSING_INTERNAL",
            "1, 0, NO_PROVIDER_IN_WINDOW, MISSING_EXTERNAL"
    })
    void classifiesNonPairsInPrecedenceOrderAndRetainsEveryCandidate(
            int internalCount, int providerCount, ReconciliationRule rule, ReconciliationCategory category) {
        var internal = IntStream.range(2, 2 + internalCount).mapToObj(
                row -> internal("PAY1", row, "2500", CAPTURED, START)).toList();
        var provider = IntStream.range(2, 2 + providerCount).mapToObj(
                row -> provider("PAY1", row, "2400", REJECTED, START)).toList();
        var output = run(internal.reversed(), provider.reversed());
        var result = output.results().getFirst();

        assertEquals(1, output.results().size());
        assertEquals(rule, result.rule());
        assertEquals(category, result.category());
        assertEquals(internal.stream().map(ReconciliationEngineTests::candidate).toList(),
                result.evidence().internalCandidates());
        assertEquals(provider.stream().map(ReconciliationEngineTests::candidate).toList(),
                result.evidence().providerCandidates());
        assertEquals(internalCount, result.evidence().internalCandidateCount());
        assertEquals(providerCount, result.evidence().providerCandidateCount());
        assertNull(result.evidence().comparison());
        assertTrue(result.evidence().mismatches().isEmpty());
        assertFalse(result.evidence().explanation().isBlank());
        assertEquals(1, output.summary().counts().get(category));
        assertEquals(1, output.summary().totalReferences());
    }

    @Test
    void filtersBothSourcesAtTheExactStartAndEndBeforeGrouping() {
        Instant before = START.minus(1, ChronoUnit.MICROS);
        Instant after = END.plus(1, ChronoUnit.MICROS);
        var atStart = internal("START", 2, "10", CAPTURED, START);
        var providerAtStart = provider("START", 2, "10", SETTLED, START);
        var output = run(List.of(atStart, internal("START", 3, "1", CAPTURED, before),
                        internal("END", 4, "1", CAPTURED, END),
                        internal("LAST", 5, "3", CAPTURED, END.minus(1, ChronoUnit.MICROS))),
                List.of(providerAtStart, provider("START", 3, "1", REJECTED, END),
                        provider("END", 4, "1", SETTLED, after),
                        provider("LAST", 5, "3", SETTLED, END.minus(1, ChronoUnit.MICROS))));

        assertEquals(List.of("LAST", "START"), output.results().stream().map(ReconciliationResult::reference).toList());
        assertEquals(List.of(EXACT_AGREEMENT, EXACT_AGREEMENT),
                output.results().stream().map(ReconciliationResult::rule).toList());
        assertEquals(List.of(candidate(atStart)), output.results().getLast().evidence().internalCandidates());
        assertEquals(List.of(candidate(providerAtStart)), output.results().getLast().evidence().providerCandidates());
        assertEquals(2, output.summary().internalRows());
        assertEquals(2, output.summary().providerRows());
    }

    @Test
    void rejectsInvalidWindowBounds() {
        assertThrows(IllegalArgumentException.class, () -> new ReportingWindow(END, START));
        assertThrows(IllegalArgumentException.class, () -> new ReportingWindow(START, START));
        assertThrows(IllegalArgumentException.class, () -> new ReportingWindow(null, END));
        assertThrows(IllegalArgumentException.class, () -> new ReportingWindow(START, null));
        assertThrows(IllegalArgumentException.class, () -> new ReportingWindow(START.plusNanos(1), END));
        assertThrows(IllegalArgumentException.class, () -> new ReportingWindow(Instant.parse("0000-12-31T23:59:59Z"), END));
        assertThrows(IllegalArgumentException.class, () -> new ReportingWindow(START, Instant.parse("+10000-01-01T00:00:00Z")));
    }

    @Test
    void returnsZeroForEveryCategoryWhenNothingIsEligible() {
        var empty = run(List.of(), List.of());
        var filtered = run(List.of(internal("OLD", 2, "9", CAPTURED, START.minusSeconds(1))),
                List.of(provider("LATE", 2, "9", SETTLED, END)));

        assertEquals(empty, filtered);
        assertTrue(empty.results().isEmpty());
        assertEquals(0, empty.summary().internalRows());
        assertEquals(0, empty.summary().providerRows());
        assertEquals(0, empty.summary().totalReferences());
        assertEquals(ReconciliationCategory.values().length, empty.summary().counts().size());
        assertTrue(empty.summary().counts().values().stream().allMatch(count -> count == 0));
    }

    @Test
    void orderingAndEvidenceAreIdenticalWhenRowsAreReorderedWithoutChangingIdentity() {
        var internal = List.of(internal("ZZ", 2, "9", CAPTURED, START), internal("A_1", 3, "7", CAPTURED, START),
                internal("A_1", 4, "7", CAPTURED, START), internal("A-1", 5, "2", CAPTURED, START));
        var provider = List.of(provider("ZZ", 2, "9", SETTLED, START), provider("A_1", 3, "7", SETTLED, START),
                provider("A_1", 4, "7", REJECTED, START), provider("A-1", 5, "2", SETTLED, START));
        var inputList = new ArrayList<>(internal);
        var input = new ReconciliationInput(WINDOW, inputList, provider);
        Collections.reverse(inputList);
        var ordered = engine.reconcile(input);
        var reversed = run(inputList, provider.reversed());

        assertEquals(ordered, reversed);
        assertEquals(List.of("A-1", "A_1", "ZZ"), ordered.results().stream().map(ReconciliationResult::reference).toList());
        assertEquals(List.of(1, 2, 3), ordered.results().stream().map(ReconciliationResult::ordinal).toList());
        assertEquals(List.of(candidate(internal.get(1)), candidate(internal.get(2))),
                ordered.results().get(1).evidence().internalCandidates());
        assertEquals(List.of(candidate(provider.get(1)), candidate(provider.get(2))),
                ordered.results().get(1).evidence().providerCandidates());
        assertEquals(internal, input.internal());
        assertEquals(4, ordered.summary().internalRows());
        assertEquals(4, ordered.summary().providerRows());
        assertSummary(ordered);
        assertThrows(UnsupportedOperationException.class, ordered.results()::clear);
        assertThrows(UnsupportedOperationException.class, ordered.summary().counts()::clear);
        assertThrows(UnsupportedOperationException.class, ordered.results().get(1).evidence().providerCandidates()::clear);
    }

    @Test
    void failsOnInconsistentEligibleInputInsteadOfReturningInvalidRecord() {
        var invalid = new SourceRecord<>(new UUID(1, 2), 2,
                new InternalPayment("PAY1", new BigDecimal("10.00"), "USD", CAPTURED, START));
        assertThrows(IllegalArgumentException.class, () -> run(List.of(invalid), List.of()));
    }

    @Test
    void reconcilesSignatureCsvFixturesWithReproducibleEvidence() throws IOException {
        var parser = new CsvImportParser();
        try (var internalFile = fixture("internal-payments.csv");
             var providerFile = fixture("provider-settlements.csv")) {
            var internal = fixtureRows(parser.parseInternal(internalFile, "internal-payments.csv"), 1);
            var provider = fixtureRows(parser.parseProvider(providerFile, "provider-settlements.csv"), 2);
            var output = run(internal, provider);
            assertEquals(List.of("PAY101", "PAY102", "PAY103", "PAY104"),
                    output.results().stream().map(ReconciliationResult::reference).toList());
            assertEquals(List.of(EXACT_AGREEMENT, GROSS_AMOUNT_DIFFERS, NO_PROVIDER_IN_WINDOW, DUPLICATE_EXTERNAL_REFERENCE),
                    output.results().stream().map(ReconciliationResult::rule).toList());

            var results = output.results();
            assertPair(results.get(0), internal.get(0), provider.get(0), "1000.00", "1000.00", "0.00", List.of());
            assertPair(results.get(1), internal.get(1), provider.get(1), "2500.00", "2400.00", "-100.00",
                    List.of(Mismatch.GROSS_AMOUNT));
            assertEquals(List.of(candidate(internal.get(2))), results.get(2).evidence().internalCandidates());
            assertTrue(results.get(2).evidence().providerCandidates().isEmpty());
            assertNull(results.get(2).evidence().comparison());
            assertTrue(results.get(2).evidence().explanation().contains("reporting window"));
            assertEquals(List.of(candidate(internal.get(3))), results.get(3).evidence().internalCandidates());
            assertEquals(List.of(candidate(provider.get(2)), candidate(provider.get(3))),
                    results.get(3).evidence().providerCandidates());
            assertNull(results.get(3).evidence().comparison());
            assertTrue(results.get(3).evidence().mismatches().isEmpty());
            assertTrue(results.get(3).evidence().explanation().contains("multiple eligible candidates"));
            assertEquals(4, output.summary().internalRows());
            assertEquals(4, output.summary().providerRows());
            assertEquals(Map.of(
                    ReconciliationCategory.MATCHED, 1, ReconciliationCategory.AMOUNT_MISMATCH, 1,
                    ReconciliationCategory.MISSING_EXTERNAL, 1, ReconciliationCategory.DUPLICATE_REFERENCE, 1,
                    ReconciliationCategory.AMBIGUOUS, 0, ReconciliationCategory.MISSING_INTERNAL, 0,
                    ReconciliationCategory.STATUS_MISMATCH, 0, INVALID_RECORD, 0), output.summary().counts());
            assertSummary(output);
        }
    }

    @Test
    void groupsAndSummarizesTenThousandRowsPerSourceWithoutLosingCandidates() {
        var internal = IntStream.range(0, 10_000).mapToObj(i -> internal(
                i < 9_990 ? "PAY" + i : "DUPLICATE", i + 2, "2500", CAPTURED, START)).toList();
        var provider = IntStream.range(0, 10_000).mapToObj(i -> provider(
                i < 9_990 ? "PAY" + i : "DUPLICATE", i + 2, "2500.0", SETTLED, START)).toList();
        var result = run(internal, provider.reversed());

        assertEquals(10_000, result.summary().internalRows());
        assertEquals(10_000, result.summary().providerRows());
        assertEquals(9_991, result.summary().totalReferences());
        assertEquals(9_990, result.summary().counts().get(MATCHED));
        assertEquals(1, result.summary().counts().get(ReconciliationCategory.AMBIGUOUS));
        assertEquals("DUPLICATE", result.results().getFirst().reference());
        assertEquals(internal.subList(9_990, 10_000).stream().map(ReconciliationEngineTests::candidate).toList(),
                result.results().getFirst().evidence().internalCandidates());
        assertEquals(provider.subList(9_990, 10_000).stream().map(ReconciliationEngineTests::candidate).toList(),
                result.results().getFirst().evidence().providerCandidates());
        assertSummary(result);
    }

    private ReconciliationOutput run(List<SourceRecord<InternalPayment>> internal,
                                     List<SourceRecord<ProviderSettlement>> provider) {
        return engine.reconcile(new ReconciliationInput(WINDOW, internal, provider));
    }

    private static SourceRecord<InternalPayment> internal(String ref, int row, String money,
                                                          InternalPayment.Status status, Instant timestamp) {
        return new SourceRecord<>(new UUID(1, row), row, new InternalPayment(ref, new BigDecimal(money), "INR", status, timestamp));
    }

    private static SourceRecord<ProviderSettlement> provider(String ref, int row, String money,
                                                             ProviderSettlement.Status status, Instant timestamp) {
        return new SourceRecord<>(new UUID(2, row), row, new ProviderSettlement(ref, new BigDecimal(money), "INR", status, timestamp));
    }

    private static Candidate candidate(SourceRecord<?> row) {
        return new Candidate(row.id(), row.rowNumber());
    }

    private static void assertPair(ReconciliationResult result, SourceRecord<InternalPayment> internal,
                                   SourceRecord<ProviderSettlement> provider, String expected, String actual,
                                   String delta, List<Mismatch> mismatches) {
        var evidence = result.evidence();
        assertEquals(List.of(candidate(internal)), evidence.internalCandidates());
        assertEquals(List.of(candidate(provider)), evidence.providerCandidates());
        assertEquals(new ReconciliationResult.Comparison(new BigDecimal(expected), new BigDecimal(actual),
                new BigDecimal(delta), CAPTURED, SETTLED, SETTLED), evidence.comparison());
        assertEquals(mismatches, evidence.mismatches());
        assertFalse(evidence.explanation().isBlank());
    }

    private static void assertSummary(ReconciliationOutput output) {
        assertEquals(output.results().size(), output.summary().totalReferences());
        assertEquals(output.results().size(), output.summary().counts().values().stream().mapToInt(Integer::intValue).sum());
        assertEquals(0, output.summary().counts().get(INVALID_RECORD));
        assertEquals(RuleVersion.V1, output.ruleVersion());
        assertEquals("v1", output.ruleVersion().code());
    }

    private static InputStream fixture(String name) {
        return Objects.requireNonNull(ReconciliationEngineTests.class.getResourceAsStream("/imports/" + name));
    }

    private static <T> List<SourceRecord<T>> fixtureRows(ValidatedImport<T> csv, long source) {
        return csv.rows().stream().map(row -> new SourceRecord<>(
                new UUID(source, row.source().rowNumber()), row.source().rowNumber(), row.value())).toList();
    }
}
