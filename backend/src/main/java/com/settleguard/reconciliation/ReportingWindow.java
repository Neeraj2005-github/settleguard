package com.settleguard.reconciliation;

import java.time.Instant;
import java.util.Objects;

/** UTC interval with an inclusive start and exclusive end. */
public record ReportingWindow(Instant start, Instant end) {
    private static final Instant MIN = Instant.parse("0001-01-01T00:00:00Z");
    private static final Instant MAX = Instant.parse("9999-12-31T23:59:59.999999Z");

    public ReportingWindow {
        if (!supported(start) || !supported(end) || !start.isBefore(end)) {
            throw new IllegalArgumentException(
                    "Window requires start < end and UTC instants in years 0001–9999 at microsecond precision.");
        }
    }

    public boolean contains(Instant timestamp) {
        Objects.requireNonNull(timestamp, "source timestamp");
        return !timestamp.isBefore(start) && timestamp.isBefore(end);
    }

    private static boolean supported(Instant bound) {
        return bound != null && !bound.isBefore(MIN) && !bound.isAfter(MAX) && bound.getNano() % 1_000 == 0;
    }
}
