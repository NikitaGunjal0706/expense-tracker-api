package com.nikita.expense_tracker.service;

import com.nikita.expense_tracker.exception.TooManyRequestsException;
import com.nikita.expense_tracker.support.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AiUsageLimiterTest {

    private MutableClock clock;
    private AiUsageLimiter limiter;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-12-22T10:00:00Z"));
        limiter = new AiUsageLimiter(clock, 3);
    }

    @Test
    void theFourthCallInAnHour_isRefused() {
        limiter.checkAndRecord(1L);
        limiter.checkAndRecord(1L);
        limiter.checkAndRecord(1L);

        assertThatThrownBy(() -> limiter.checkAndRecord(1L)).isInstanceOf(TooManyRequestsException.class);
    }

    @Test
    void theAllowanceComesBackAfterTheHourPasses() {
        for (int i = 0; i < 3; i++) {
            limiter.checkAndRecord(1L);
        }
        clock.advance(Duration.ofMinutes(61));

        assertThatCode(() -> limiter.checkAndRecord(1L)).doesNotThrowAnyException();
    }

    @Test
    void eachUserHasTheirOwnAllowance() {
        for (int i = 0; i < 3; i++) {
            limiter.checkAndRecord(1L);
        }

        assertThatCode(() -> limiter.checkAndRecord(2L)).doesNotThrowAnyException();
    }
}
