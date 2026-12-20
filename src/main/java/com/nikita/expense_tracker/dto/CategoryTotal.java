package com.nikita.expense_tracker.dto;

import java.math.BigDecimal;

/** One row of the "spending per category" summary, computed by MySQL (GROUP BY). */
public record CategoryTotal(String category, BigDecimal total, Long count) {
}
