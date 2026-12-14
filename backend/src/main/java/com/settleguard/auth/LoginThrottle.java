package com.settleguard.auth;

import com.settleguard.common.ApiFailure;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Component
class LoginThrottle {
    private static final int MAX_BUCKETS = 4_096;
    private static final int LIMIT = 5;
    private final Clock clock;
    private final Map<String, Bucket> buckets = new HashMap<>();

    LoginThrottle(Clock clock) {
        this.clock = clock;
    }

    synchronized List<String> acquire(String address, String username) {
        List<String> keys = List.of("ip:" + address, "user:" + username);
        Instant cutoff = clock.instant().minusSeconds(60);
        buckets.values().removeIf(bucket -> {
            while (!bucket.failures.isEmpty() && !bucket.failures.getFirst().isAfter(cutoff)) {
                bucket.failures.removeFirst();
            }
            return bucket.inFlight == 0 && bucket.failures.isEmpty();
        });
        long newKeys = keys.stream().filter(key -> !buckets.containsKey(key)).count();
        if (buckets.size() + newKeys > MAX_BUCKETS || keys.stream().anyMatch(this::atLimit)) {
            throw new ApiFailure(429, "LOGIN_THROTTLED", "Too many attempts. Try again later.");
        }
        keys.forEach(key -> buckets.computeIfAbsent(key, ignored -> new Bucket()).inFlight++);
        return keys;
    }

    synchronized void finish(List<String> keys, boolean failed) {
        Instant now = clock.instant();
        for (String key : keys) {
            Bucket bucket = buckets.get(key);
            bucket.inFlight--;
            if (failed) {
                bucket.failures.addLast(now);
            }
        }
    }

    private boolean atLimit(String key) {
        Bucket bucket = buckets.get(key);
        return bucket != null && bucket.failures.size() + bucket.inFlight >= LIMIT;
    }

    private static final class Bucket {
        private final ArrayDeque<Instant> failures = new ArrayDeque<>();
        private int inFlight;
    }
}
