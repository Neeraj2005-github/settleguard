package com.settleguard.statements;

import java.math.BigDecimal;
import java.time.Instant;

public record ProviderSettlement(String reference, BigDecimal grossAmount, String currency,
                                 Status providerStatus, Instant settledAt) {
    public enum Status {
        SETTLED, REJECTED, PENDING
    }
}
