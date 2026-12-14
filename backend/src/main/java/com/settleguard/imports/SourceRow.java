package com.settleguard.imports;

import java.util.Map;

/** Record number includes the header as record 1. Values are decoded CSV fields. */
public record SourceRow(int rowNumber, Map<String, String> rawFields) {
    public SourceRow {
        rawFields = Map.copyOf(rawFields);
    }
}
