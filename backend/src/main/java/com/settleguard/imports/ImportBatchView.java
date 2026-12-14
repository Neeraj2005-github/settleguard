package com.settleguard.imports;

import java.time.Instant;
import java.util.UUID;

/** Immutable response projection for one accepted import. */
public record ImportBatchView(UUID id, SourceType sourceType, String originalName, String fileSha256,
                              int fileSize, int rowCount, Instant createdAt) {
}
