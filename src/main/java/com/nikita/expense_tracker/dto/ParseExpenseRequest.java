package com.nikita.expense_tracker.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ParseExpenseRequest(
        @NotBlank(message = "text is required")
        @Size(max = 300, message = "text must be at most 300 characters")
        String text) {
}
