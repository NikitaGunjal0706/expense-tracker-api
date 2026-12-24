package com.nikita.expense_tracker.dto;

import java.math.BigDecimal;

/** One row of the monthly spending table, produced by a SQL GROUP BY. */
public record MonthlyCategoryTotal(Integer year, Integer month, String category, BigDecimal total) {
}
