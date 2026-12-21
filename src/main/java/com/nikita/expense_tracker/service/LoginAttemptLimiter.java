package com.nikita.expense_tracker.service;

import com.nikita.expense_tracker.exception.TooManyRequestsException;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;

/**
 * Slows down password guessing: after 5 failed logins for the same email within 15 minutes,
 * further attempts are refused until the window passes. In-memory, so it is per server instance
 * and resets on restart (fine for a single-instance deployment).
 */
@Component
public class LoginAttemptLimiter {

    static final int MAX_FAILURES = 5;
    static final Duration WINDOW = Duration.ofMinutes(15);
    private static final int MAX_TRACKED_KEYS = 10_000;

    private final Clock clock;
    private final Map<String, Deque<Instant>> failures = new HashMap<>();

    public LoginAttemptLimiter(Clock clock) {
        this.clock = clock;
    }

    public synchronized void checkAllowed(String key) {
        Deque<Instant> recent = pruned(key);
        if (recent.size() >= MAX_FAILURES) {
            throw new TooManyRequestsException("Too many failed login attempts. Please try again in a few minutes.");
        }
    }

    public synchronized void recordFailure(String key) {
        if (failures.size() >= MAX_TRACKED_KEYS) {
            Instant cutoff = clock.instant().minus(WINDOW);
            failures.values().removeIf(d -> d.isEmpty() || d.peekLast().isBefore(cutoff));
        }
        pruned(key).addLast(clock.instant());
    }

    public synchronized void reset(String key) {
        failures.remove(key);
    }

    private Deque<Instant> pruned(String key) {
        Deque<Instant> deque = failures.computeIfAbsent(key, k -> new ArrayDeque<>());
        Instant cutoff = clock.instant().minus(WINDOW);
        while (!deque.isEmpty() && deque.peekFirst().isBefore(cutoff)) {
            deque.removeFirst();
        }
        return deque;
    }
}
