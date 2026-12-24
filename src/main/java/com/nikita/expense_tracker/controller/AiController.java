package com.nikita.expense_tracker.controller;

import com.nikita.expense_tracker.dto.AnomalyReport;
import com.nikita.expense_tracker.dto.AskRequest;
import com.nikita.expense_tracker.dto.AskResponse;
import com.nikita.expense_tracker.dto.ParseExpenseRequest;
import com.nikita.expense_tracker.dto.ParsedExpenseResponse;
import com.nikita.expense_tracker.service.AiInsightService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

/** AI endpoints. All need a login token; the user always comes from the token. */
@RestController
@RequestMapping("/api/ai")
public class AiController {

    private final AiInsightService aiInsightService;

    public AiController(AiInsightService aiInsightService) {
        this.aiInsightService = aiInsightService;
    }

    /** Ask a question about your spending. Answer is structured: summary, findings, suggestion. */
    @PostMapping("/ask")
    public AskResponse ask(Principal principal, @Valid @RequestBody AskRequest request) {
        return aiInsightService.ask(userId(principal), request.question());
    }

    /** Turns "paid 450 for groceries yesterday" into a PREVIEW. Nothing is saved until the user confirms. */
    @PostMapping("/parse-expense")
    public ParsedExpenseResponse parseExpense(Principal principal, @Valid @RequestBody ParseExpenseRequest request) {
        return aiInsightService.parseExpense(userId(principal), request.text());
    }

    /** Categories where the latest month is unusually high (found by SQL, explained by the AI). */
    @GetMapping("/anomalies")
    public AnomalyReport anomalies(Principal principal) {
        return aiInsightService.anomalies(userId(principal));
    }

    private static Long userId(Principal principal) {
        return Long.valueOf(principal.getName());
    }
}
