package com.settleguard.reconciliation;

import com.settleguard.statements.ProviderSettlement;
import com.settleguard.transactions.InternalPayment;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** The caller supplies the normalized rows of one selected batch per source. */
public record ReconciliationInput(ReportingWindow window,
                                  List<SourceRecord<InternalPayment>> internal,
                                  List<SourceRecord<ProviderSettlement>> provider) {
    public ReconciliationInput {
        Objects.requireNonNull(window, "window");
        internal = List.copyOf(internal);
        provider = List.copyOf(provider);
    }

    /** Carries the persisted row identity and record number without raw CSV fields. */
    public record SourceRecord<T>(UUID id, int rowNumber, T value) {
        public SourceRecord {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(value, "value");
            if (rowNumber < 2 || rowNumber > 10_001) {
                throw new IllegalArgumentException("Source row number must be between 2 and 10001.");
            }
        }
    }
}
