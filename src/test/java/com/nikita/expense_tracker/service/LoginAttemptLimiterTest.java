package com.nikita.expense_tracker.service;

import com.nikita.expense_tracker.exception.TooManyRequestsException;
import com.nikita.expense_tracker.support.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoginAttemptLimiterTest {

    private MutableClock clock;
    private LoginAttemptLimiter limiter;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-12-21T10:00:00Z"));
        limiter = new LoginAttemptLimiter(clock);
    }

    private void fail(String key, int times) {
        for (int i = 0; i < times; i++) {
            limiter.recordFailure(key);
        }
    }

    @Test
    void fourFailures_stillAllowed() {
        fail("a@b.com", 4);

        assertThatCode(() -> limiter.checkAllowed("a@b.com")).doesNotThrowAnyException();
    }

    @Test
    void fiveFailures_blocksFurtherAttempts() {
        fail("a@b.com", 5);

        assertThatThrownBy(() -> limiter.checkAllowed("a@b.com")).isInstanceOf(TooManyRequestsException.class);
    }

    @Test
    void blockLiftsAfterTheWindowPasses() {
        fail("a@b.com", 5);
        clock.advance(Duration.ofMinutes(16));

        assertThatCode(() -> limiter.checkAllowed("a@b.com")).doesNotThrowAnyException();
    }

    @Test
    void otherEmailsAreNotAffected() {
        fail("a@b.com", 5);

        assertThatCode(() -> limiter.checkAllowed("someone@else.com")).doesNotThrowAnyException();
    }

    @Test
    void successfulLoginClearsTheCounter() {
        fail("a@b.com", 4);
        limiter.reset("a@b.com");
        fail("a@b.com", 4);

        assertThatCode(() -> limiter.checkAllowed("a@b.com")).doesNotThrowAnyException();
    }
}
