package com.settleguard.reconciliation;

import com.settleguard.reconciliation.ReconciliationInput.SourceRecord;
import com.settleguard.reconciliation.ReconciliationResult.Candidate;
import com.settleguard.reconciliation.ReconciliationResult.Comparison;
import com.settleguard.reconciliation.ReconciliationResult.Evidence;
import com.settleguard.reconciliation.ReconciliationResult.Mismatch;
import com.settleguard.statements.ProviderSettlement;
import com.settleguard.transactions.InternalPayment;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

public final class ReconciliationEngine {
    private static final Pattern CANONICAL_REFERENCE = Pattern.compile("[A-Z0-9][A-Z0-9_-]{0,63}");
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("99999999999999999.99");
    private static final Comparator<Candidate> CANDIDATE_ORDER =
            Comparator.comparingInt(Candidate::rowNumber).thenComparing(Candidate::id);

    public ReconciliationOutput reconcile(ReconciliationInput input) {
        Objects.requireNonNull(input, "input");
        var groups = new HashMap<String, Candidates>();
        int internalRows = 0;
        int providerRows = 0;
        for (var record : input.internal()) {
            var row = record.value();
            if (input.window().contains(row.occurredAt())) {
                requireNormalized(row.reference(), row.currency(), row.grossAmount(), row.paymentStatus());
                groups.computeIfAbsent(row.reference(), ignored -> new Candidates()).internal.add(record);
                internalRows++;
            }
        }
        for (var record : input.provider()) {
            var row = record.value();
            if (input.window().contains(row.settledAt())) {
                requireNormalized(row.reference(), row.currency(), row.grossAmount(), row.providerStatus());
                groups.computeIfAbsent(row.reference(), ignored -> new Candidates()).provider.add(record);
                providerRows++;
            }
        }

        var references = new ArrayList<>(groups.keySet());
        references.sort(Comparator.naturalOrder());
        var counts = new EnumMap<ReconciliationCategory, Integer>(ReconciliationCategory.class);
        for (var category : ReconciliationCategory.values()) {
            counts.put(category, 0);
        }

        var results = new ArrayList<ReconciliationResult>(references.size());
        for (String reference : references) {
            var group = groups.get(reference);
            var decision = classify(group);
            var evidence = new Evidence(orderedEvidence(group.internal), orderedEvidence(group.provider),
                    decision.comparison(), decision.mismatches(), decision.rule().explanation());
            var result = new ReconciliationResult(results.size() + 1, reference, decision.rule(), RuleVersion.V1, evidence);
            results.add(result);
            counts.merge(result.category(), 1, Integer::sum);
        }
        return new ReconciliationOutput(input.window(), RuleVersion.V1, results,
                new ReconciliationOutput.Summary(internalRows, providerRows, results.size(), counts));
    }

    private static Decision classify(Candidates group) {
        int internal = group.internal.size();
        int provider = group.provider.size();
        if (internal > 1 && provider > 1) {
            return Decision.withoutPair(ReconciliationRule.MULTIPLE_CANDIDATES_BOTH);
        }
        if (internal > 1) {
            return Decision.withoutPair(ReconciliationRule.DUPLICATE_INTERNAL_REFERENCE);
        }
        if (provider > 1) {
            return Decision.withoutPair(ReconciliationRule.DUPLICATE_EXTERNAL_REFERENCE);
        }
        if (internal == 0) {
            return Decision.withoutPair(ReconciliationRule.NO_INTERNAL_IN_WINDOW);
        }
        if (provider == 0) {
            return Decision.withoutPair(ReconciliationRule.NO_PROVIDER_IN_WINDOW);
        }
        return compare(group.internal.getFirst().value(), group.provider.getFirst().value());
    }

    private static Decision compare(InternalPayment internal, ProviderSettlement provider) {
        BigDecimal expected = internal.grossAmount().setScale(2);
        BigDecimal actual = provider.grossAmount().setScale(2);
        var expectedStatus = switch (internal.paymentStatus()) {
            case CAPTURED -> ProviderSettlement.Status.SETTLED;
            case FAILED -> ProviderSettlement.Status.REJECTED;
            case PENDING -> ProviderSettlement.Status.PENDING;
        };
        var comparison = new Comparison(expected, actual, actual.subtract(expected),
                internal.paymentStatus(), expectedStatus, provider.providerStatus());

        boolean amountDiffers = actual.compareTo(expected) != 0;
        boolean statusDiffers = provider.providerStatus() != expectedStatus;
        if (amountDiffers) {
            var mismatches = statusDiffers ? List.of(Mismatch.GROSS_AMOUNT, Mismatch.STATUS) : List.of(Mismatch.GROSS_AMOUNT);
            return new Decision(ReconciliationRule.GROSS_AMOUNT_DIFFERS, comparison, mismatches);
        }
        if (statusDiffers) {
            return new Decision(ReconciliationRule.STATUS_INCOMPATIBLE, comparison, List.of(Mismatch.STATUS));
        }
        return new Decision(ReconciliationRule.EXACT_AGREEMENT, comparison, List.of());
    }

    private static <T> List<Candidate> orderedEvidence(List<SourceRecord<T>> records) {
        var evidence = new ArrayList<Candidate>(records.size());
        for (var record : records) {
            evidence.add(new Candidate(record.id(), record.rowNumber()));
        }
        for (int i = 1; i < evidence.size(); i++) {
            if (CANDIDATE_ORDER.compare(evidence.get(i - 1), evidence.get(i)) > 0) {
                evidence.sort(CANDIDATE_ORDER);
                break;
            }
        }
        return evidence;
    }

    private static void requireNormalized(String reference, String currency, BigDecimal amount, Enum<?> status) {
        if (reference == null || !CANONICAL_REFERENCE.matcher(reference).matches()
                || !"INR".equals(currency) || status == null || amount == null
                || amount.signum() < 0 || amount.compareTo(MAX_AMOUNT) > 0 || amount.stripTrailingZeros().scale() > 2) {
            throw new IllegalArgumentException("An eligible source record violates reconciliation v1 input invariants.");
        }
    }

    private static final class Candidates {
        private final List<SourceRecord<InternalPayment>> internal = new ArrayList<>();
        private final List<SourceRecord<ProviderSettlement>> provider = new ArrayList<>();
    }

    private record Decision(ReconciliationRule rule, Comparison comparison, List<Mismatch> mismatches) {
        private static Decision withoutPair(ReconciliationRule rule) {
            return new Decision(rule, null, List.of());
        }
    }
}
