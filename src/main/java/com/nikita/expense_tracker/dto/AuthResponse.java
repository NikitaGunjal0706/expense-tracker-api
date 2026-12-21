package com.nikita.expense_tracker.dto;

/** Send "Authorization: Bearer <token>" on every other request. */
public record AuthResponse(String token, String tokenType, long expiresInSeconds) {
}
