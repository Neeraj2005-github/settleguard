package com.settleguard.auth;

import com.settleguard.common.ApiFailure;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PasswordPolicyTests {
    @Test
    void appliesUtf8LengthWithoutTrimmingOrTruncating() {
        assertFalse(Passwords.valid("a".repeat(11)));
        assertTrue(Passwords.valid(" ".repeat(12)));
        assertTrue(Passwords.valid("é".repeat(36)));
        assertFalse(Passwords.valid("é".repeat(36) + "a"));
        String boundary = "é".repeat(36);
        var encoder = Passwords.encoder();
        assertTrue(encoder.matches(boundary, encoder.encode(boundary)));
        assertFalse(Passwords.valid("a".repeat(73)));
        assertEquals("operator.1", Passwords.username("OPERATOR.1"));
        assertThrows(IllegalArgumentException.class, () -> Passwords.username(" operator"));
        assertThrows(IllegalArgumentException.class, () -> Passwords.username("operátor"));
    }

    @Test
    void throttlesEitherIpOrUsernameAndCountsConcurrentAttempts() {
        var throttle = new LoginThrottle(Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
        for (int i = 0; i < 5; i++) {
            var reservation = throttle.acquire("same-ip", "name-" + i);
            throttle.finish(reservation, true);
        }
        assertEquals(429, assertThrows(ApiFailure.class, () -> throttle.acquire("same-ip", "other")).status());
        for (int i = 0; i < 5; i++) {
            throttle.acquire("ip-" + i, "same-user");
        }
        assertEquals(429, assertThrows(ApiFailure.class, () -> throttle.acquire("new-ip", "same-user")).status());
    }
}
