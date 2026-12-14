package com.settleguard.reconciliation;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

public record ReconciliationOutput(ReportingWindow window, RuleVersion ruleVersion,
                                   List<ReconciliationResult> results, Summary summary) {
    public ReconciliationOutput {
        results = List.copyOf(results);
    }

    public record Summary(int internalRows, int providerRows, int totalReferences,
                          Map<ReconciliationCategory, Integer> counts) {
        public Summary {
            var ordered = new EnumMap<ReconciliationCategory, Integer>(ReconciliationCategory.class);
            ordered.putAll(counts);
            counts = Collections.unmodifiableMap(ordered);
        }
    }
}
