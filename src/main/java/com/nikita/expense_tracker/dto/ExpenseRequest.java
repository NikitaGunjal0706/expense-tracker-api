package com.nikita.expense_tracker.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Body of POST /api/expenses. */
public record ExpenseRequest(
        @NotBlank(message = "title is required")
        @Size(max = 255, message = "title must be at most 255 characters")
        String title,

        @NotNull(message = "amount is required")
        @DecimalMin(value = "0.00", message = "amount cannot be negative")
        @Digits(integer = 10, fraction = 2, message = "amount must have at most 10 digits and 2 decimals")
        BigDecimal amount,

        @Size(max = 100, message = "category must be at most 100 characters")
        String category,

        LocalDate date) {
}
