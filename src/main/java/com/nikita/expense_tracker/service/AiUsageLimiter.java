package com.nikita.expense_tracker.service;

import com.nikita.expense_tracker.exception.TooManyRequestsException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;

/**
 * Caps how many AI calls one user can make per hour, so a single account (or a buggy script)
 * cannot run up the Gemini bill. In-memory: per server instance, resets on restart.
 */
@Component
public class AiUsageLimiter {

    private static final Duration WINDOW = Duration.ofHours(1);

    private final Clock clock;
    private final int maxCallsPerHour;
    private final Map<Long, Deque<Instant>> calls = new HashMap<>();

    public AiUsageLimiter(Clock clock, @Value("${app.ai.max-calls-per-hour:20}") int maxCallsPerHour) {
        this.clock = clock;
        this.maxCallsPerHour = maxCallsPerHour;
    }

    /** Counts this call, or refuses it when the user has used up the hour's allowance. */
    public synchronized void checkAndRecord(Long userId) {
        Instant now = clock.instant();
        Deque<Instant> recent = calls.computeIfAbsent(userId, id -> new ArrayDeque<>());
        Instant cutoff = now.minus(WINDOW);
        while (!recent.isEmpty() && recent.peekFirst().isBefore(cutoff)) {
            recent.removeFirst();
        }
        if (recent.size() >= maxCallsPerHour) {
            throw new TooManyRequestsException(
                    "AI usage limit reached (" + maxCallsPerHour + " requests per hour). Please try again later.");
        }
        recent.addLast(now);
    }
}
