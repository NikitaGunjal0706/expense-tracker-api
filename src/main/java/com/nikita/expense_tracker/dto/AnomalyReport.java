package com.nikita.expense_tracker.dto;

import java.util.List;

/** explanation is null when the AI is unavailable: the findings are still valid. */
public record AnomalyReport(String basedOnMonth, List<AnomalyFinding> findings, String explanation) {
}
