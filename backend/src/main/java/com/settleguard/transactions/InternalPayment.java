package com.settleguard.transactions;

import java.math.BigDecimal;
import java.time.Instant;

public record InternalPayment(String reference, BigDecimal grossAmount, String currency,
                              Status paymentStatus, Instant occurredAt) {
    public enum Status {
        CAPTURED, FAILED, PENDING
    }
}
