package com.worktrail.api.security;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Small in-memory sliding-window limiter for pairing attempts. A single API
 * instance is assumed; replace with Redis if the API is scaled horizontally.
 */
@Component
public class PairingRateLimiter {

    static final int MAX_ATTEMPTS = 10;
    static final Duration WINDOW = Duration.ofMinutes(1);

    private final Clock clock;
    private final Map<String, Deque<Instant>> attempts = new ConcurrentHashMap<>();

    public PairingRateLimiter() {
        this(Clock.systemUTC());
    }

    PairingRateLimiter(Clock clock) {
        this.clock = clock;
    }

    public boolean tryAcquire(String key) {
        Instant now = Instant.now(clock);
        synchronized (attempts) {
            Deque<Instant> window = attempts.computeIfAbsent(key, ignored -> new ArrayDeque<>());
            prune(window, now);
            if (window.size() >= MAX_ATTEMPTS) {
                return false;
            }
            window.addLast(now);
            if (attempts.size() > 10_000) {
                attempts.entrySet().removeIf(entry -> entry.getValue().isEmpty());
            }
            return true;
        }
    }

    public long retryAfterSeconds(String key) {
        Instant now = Instant.now(clock);
        synchronized (attempts) {
            Deque<Instant> window = attempts.get(key);
            if (window == null || window.isEmpty()) {
                return 0;
            }
            long seconds = Duration.between(now, window.peekFirst().plus(WINDOW)).toSeconds();
            return Math.max(1, seconds);
        }
    }

    private static void prune(Deque<Instant> window, Instant now) {
        Instant cutoff = now.minus(WINDOW);
        while (!window.isEmpty() && !window.peekFirst().isAfter(cutoff)) {
            window.removeFirst();
        }
    }
}
