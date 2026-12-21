package com.nikita.expense_tracker.exception;

import java.time.Instant;
import java.util.Map;

/** The single JSON shape every error response uses. */
public record ApiError(
        Instant timestamp,
        int status,
        String error,
        String message,
        Map<String, String> fieldErrors) {
}
