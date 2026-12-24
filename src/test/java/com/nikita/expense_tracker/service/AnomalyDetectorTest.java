package com.nikita.expense_tracker.service;

import com.nikita.expense_tracker.dto.MonthlyCategoryTotal;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AnomalyDetectorTest {

    private static MonthlyCategoryTotal row(int year, int month, String category, String total) {
        return new MonthlyCategoryTotal(year, month, category, new BigDecimal(total));
    }

    @Test
    void aClearSpike_isFlaggedWithExactNumbers() {
        AnomalyDetector.Result result = AnomalyDetector.detect(List.of(
                row(2026, 8, "Food", "400.00"), row(2026, 9, "Food", "400.00"),
                row(2026, 10, "Food", "400.00"), row(2026, 11, "Food", "900.00")));

        assertThat(result.month()).isEqualTo("2026-11");
        assertThat(result.findings()).hasSize(1);
        var finding = result.findings().get(0);
        assertThat(finding.category()).isEqualTo("Food");
        assertThat(finding.thisMonth()).isEqualByComparingTo("900.00");
        assertThat(finding.usualMonthly()).isEqualByComparingTo("400.00");
        assertThat(finding.percentAbove()).isEqualByComparingTo("125");
    }

    @Test
    void notEnoughHistory_meansNothingIsFlagged() {
        AnomalyDetector.Result result = AnomalyDetector.detect(List.of(
                row(2026, 10, "Food", "400.00"), row(2026, 11, "Food", "900.00")));

        assertThat(result.findings()).isEmpty();
    }

    @Test
    void aBigRatioOnATinyAmount_isNotFlagged() {
        AnomalyDetector.Result result = AnomalyDetector.detect(List.of(
                row(2026, 8, "Snacks", "50.00"), row(2026, 9, "Snacks", "50.00"),
                row(2026, 10, "Snacks", "50.00"), row(2026, 11, "Snacks", "120.00")));

        assertThat(result.findings()).isEmpty();   // 2.4x, but only 70 more, below the minimum increase
    }

    @Test
    void aSteadyCategory_isNotFlagged() {
        AnomalyDetector.Result result = AnomalyDetector.detect(List.of(
                row(2026, 8, "Bills", "1000.00"), row(2026, 9, "Bills", "1050.00"),
                row(2026, 10, "Bills", "990.00"), row(2026, 11, "Bills", "1100.00")));

        assertThat(result.findings()).isEmpty();
    }

    @Test
    void aCategoryWithNoSpendingInTheLatestMonth_isIgnored() {
        AnomalyDetector.Result result = AnomalyDetector.detect(List.of(
                row(2026, 7, "Travel", "500.00"), row(2026, 8, "Travel", "500.00"),
                row(2026, 9, "Travel", "500.00"), row(2026, 10, "Travel", "500.00"),
                row(2026, 11, "Food", "300.00")));

        assertThat(result.month()).isEqualTo("2026-11");
        assertThat(result.findings()).isEmpty();
    }

    @Test
    void biggestIncreaseComesFirst() {
        AnomalyDetector.Result result = AnomalyDetector.detect(List.of(
                row(2026, 8, "Food", "400.00"), row(2026, 9, "Food", "400.00"),
                row(2026, 10, "Food", "400.00"), row(2026, 11, "Food", "700.00"),
                row(2026, 8, "Travel", "300.00"), row(2026, 9, "Travel", "300.00"),
                row(2026, 10, "Travel", "300.00"), row(2026, 11, "Travel", "1500.00")));

        assertThat(result.findings()).extracting("category").containsExactly("Travel", "Food");
    }

    @Test
    void noData_givesAnEmptyResult() {
        AnomalyDetector.Result result = AnomalyDetector.detect(List.of());

        assertThat(result.month()).isNull();
        assertThat(result.findings()).isEmpty();
    }
}
