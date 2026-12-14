package com.settleguard.imports;

import java.util.List;

public record ValidatedImport<R>(Metadata metadata, List<Row<R>> rows) {
    public ValidatedImport {
        rows = List.copyOf(rows);
    }

    public record Row<R>(R value, SourceRow source) {
    }

    public record Metadata(SourceType sourceType, String originalName, String fileSha256,
                           int fileSize, int rowCount) {
    }
}
