package com.nikita.expense_tracker.service;

import com.nikita.expense_tracker.dto.AnomalyFinding;
import com.nikita.expense_tracker.dto.MonthlyCategoryTotal;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Finds unusually high spending with plain, explainable rules (no AI involved):
 * take the latest month that has data; for each category compare it with the average of the earlier
 * months in which that category had spending. Flag it when it is at least 1.5x the usual amount AND
 * at least 100 higher (so tiny amounts do not trigger), and only when there are 3+ earlier months to compare with.
 */
public final class AnomalyDetector {

    static final int MIN_BASELINE_MONTHS = 3;
    static final BigDecimal RATIO = new BigDecimal("1.5");
    static final BigDecimal MIN_INCREASE = new BigDecimal("100");
    static final int MAX_FINDINGS = 5;

    public record Result(String month, List<AnomalyFinding> findings) {
    }

    private AnomalyDetector() {
    }

    public static Result detect(List<MonthlyCategoryTotal> rows) {
        if (rows.isEmpty()) {
            return new Result(null, List.of());
        }
        YearMonth target = rows.stream()
                .map(r -> YearMonth.of(r.year(), r.month()))
                .max(Comparator.naturalOrder())
                .orElseThrow();

        Map<String, Map<YearMonth, BigDecimal>> byCategory = new HashMap<>();
        for (MonthlyCategoryTotal row : rows) {
            byCategory.computeIfAbsent(row.category(), k -> new HashMap<>())
                    .merge(YearMonth.of(row.year(), row.month()), row.total(), BigDecimal::add);
        }

        List<AnomalyFinding> findings = new ArrayList<>();
        byCategory.forEach((category, months) -> {
            BigDecimal current = months.get(target);
            if (current == null) {
                return;
            }
            List<BigDecimal> earlier = months.entrySet().stream()
                    .filter(e -> e.getKey().isBefore(target))
                    .map(Map.Entry::getValue)
                    .toList();
            if (earlier.size() < MIN_BASELINE_MONTHS) {
                return;
            }
            BigDecimal usual = earlier.stream().reduce(BigDecimal.ZERO, BigDecimal::add)
                    .divide(BigDecimal.valueOf(earlier.size()), 2, RoundingMode.HALF_UP);
            if (usual.signum() <= 0) {
                return;
            }
            BigDecimal increase = current.subtract(usual);
            if (current.compareTo(usual.multiply(RATIO)) >= 0 && increase.compareTo(MIN_INCREASE) >= 0) {
                BigDecimal percentAbove = increase.multiply(BigDecimal.valueOf(100))
                        .divide(usual, 0, RoundingMode.HALF_UP);
                findings.add(new AnomalyFinding(category, target.toString(), current, usual, percentAbove));
            }
        });

        findings.sort(Comparator.comparing((AnomalyFinding f) -> f.thisMonth().subtract(f.usualMonthly())).reversed());
        return new Result(target.toString(), findings.stream().limit(MAX_FINDINGS).toList());
    }
}
