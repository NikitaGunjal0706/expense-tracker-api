package com.nikita.expense_tracker.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/** A PREVIEW of the expense the AI understood. Nothing is saved: the user confirms, then POST /api/expenses. */
public record ParsedExpenseResponse(String title, BigDecimal amount, String category, LocalDate date) {
}
