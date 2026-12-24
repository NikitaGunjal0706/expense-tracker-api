package com.nikita.expense_tracker.dto;

import java.math.BigDecimal;

/** A category whose latest month is unusually high. All numbers come from SQL data, not from the AI. */
public record AnomalyFinding(String category, String month, BigDecimal thisMonth,
                             BigDecimal usualMonthly, BigDecimal percentAbove) {
}
