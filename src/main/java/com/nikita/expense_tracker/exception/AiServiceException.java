package com.nikita.expense_tracker.exception;

/** The AI provider is unreachable, slow, misconfigured, or returned garbage. Message is safe to show users. */
public class AiServiceException extends RuntimeException {
    public AiServiceException(String message) {
        super(message);
    }
}
