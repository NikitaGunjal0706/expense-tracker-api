package com.nikita.expense_tracker.dto;

import java.math.BigDecimal;

/** Raw, UNTRUSTED output of the AI. Never saved directly: it is validated into a ParsedExpenseResponse first. */
public record ParsedExpenseDraft(String title, BigDecimal amount, String category, String date) {
}
