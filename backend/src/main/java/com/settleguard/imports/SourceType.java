package com.settleguard.imports;

import java.util.List;

public enum SourceType {
    INTERNAL("payment_status", "occurred_at"),
    PROVIDER("provider_status", "settled_at");

    private final List<String> header;

    SourceType(String statusColumn, String timestampColumn) {
        header = List.of("reference", "gross_amount", "currency", statusColumn, timestampColumn);
    }

    public List<String> header() {
        return header;
    }
}
