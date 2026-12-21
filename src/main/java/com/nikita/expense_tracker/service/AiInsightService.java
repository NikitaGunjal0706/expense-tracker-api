package com.nikita.expense_tracker.service;

import com.nikita.expense_tracker.dto.CategoryTotal;
import com.nikita.expense_tracker.dto.ExpenseResponse;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Builds a SMALL, bounded summary (SQL totals + 20 recent rows) and hands it to Gemini.
 * The old code sent every row in the table: token bomb, slow, and a data-exposure risk.
 */
@Service
public class AiInsightService {

    static final int RECENT_LIMIT = 20;
    private static final int MAX_TITLE_LENGTH = 60;

    private final ExpenseService expenseService;
    private final GeminiService geminiService;

    public AiInsightService(ExpenseService expenseService, GeminiService geminiService) {
        this.expenseService = expenseService;
        this.geminiService = geminiService;
    }

    public String answer(Long userId, String question) {
        return geminiService.ask(question, buildContext(userId));
    }

    String buildContext(Long userId) {
        StringBuilder sb = new StringBuilder();
        sb.append("Total spent (all time): ").append(expenseService.total(userId).toPlainString()).append('\n');

        sb.append("Spending by category (highest first):\n");
        List<CategoryTotal> totals = expenseService.categoryTotals(userId);
        for (CategoryTotal t : totals) {
            sb.append("- ").append(clean(t.category())).append(": ")
                    .append(t.total().toPlainString())
                    .append(" (").append(t.count()).append(" expenses)\n");
        }

        sb.append("Most recent expenses (newest first):\n");
        for (ExpenseResponse e : expenseService.recent(userId, RECENT_LIMIT)) {
            sb.append("- ").append(e.date()).append(" | ").append(clean(e.category()))
                    .append(" | ").append(clean(e.title()))
                    .append(" | ").append(e.amount().toPlainString()).append('\n');
        }
        return sb.toString();
    }

    /** Expense titles are user-typed text. Remove anything that could fake our <data> boundary or add lines. */
    private static String clean(String s) {
        String cleaned = s.replaceAll("[<>\\r\\n]", " ").trim();
        return cleaned.length() > MAX_TITLE_LENGTH ? cleaned.substring(0, MAX_TITLE_LENGTH) : cleaned;
    }
}
