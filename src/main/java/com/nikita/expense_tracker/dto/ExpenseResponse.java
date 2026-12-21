package com.nikita.expense_tracker.dto;

import com.nikita.expense_tracker.model.Expense;

import java.math.BigDecimal;
import java.time.LocalDate;

public record ExpenseResponse(
        Long id,
        String title,
        BigDecimal amount,
        String category,
        LocalDate date,
        Long version) {

    public static ExpenseResponse from(Expense e) {
        return new ExpenseResponse(e.getId(), e.getTitle(), e.getAmount(),
                e.getCategory(), e.getDate(), e.getVersion());
    }
}
