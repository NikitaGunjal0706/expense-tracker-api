package com.nikita.expense_tracker.controller;

import com.nikita.expense_tracker.dto.AskRequest;
import com.nikita.expense_tracker.dto.AskResponse;
import com.nikita.expense_tracker.dto.CategoryTotal;
import com.nikita.expense_tracker.dto.ExpenseRequest;
import com.nikita.expense_tracker.dto.ExpenseResponse;
import com.nikita.expense_tracker.dto.ExpenseUpdateRequest;
import com.nikita.expense_tracker.dto.PageResponse;
import com.nikita.expense_tracker.dto.TotalResponse;
import com.nikita.expense_tracker.service.AiInsightService;
import com.nikita.expense_tracker.service.ExpenseService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.security.Principal;
import java.util.List;

/**
 * Every endpoint needs a valid login token (enforced in SecurityConfig). The user is taken from the
 * token itself, never from anything the client sends in the URL or body, so users cannot impersonate each other.
 */
@RestController
@RequestMapping("/api/expenses")
public class ExpenseController {

    private final ExpenseService expenseService;
    private final AiInsightService aiInsightService;

    public ExpenseController(ExpenseService expenseService, AiInsightService aiInsightService) {
        this.expenseService = expenseService;
        this.aiInsightService = aiInsightService;
    }

    @PostMapping
    public ResponseEntity<ExpenseResponse> create(
            Principal principal,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody ExpenseRequest request) {
        ExpenseService.CreateResult result = expenseService.create(userId(principal), idempotencyKey, request);
        if (result.created()) {
            return ResponseEntity.created(URI.create("/api/expenses/" + result.expense().id()))
                    .body(result.expense());
        }
        // A retry of a request we already handled: same answer as the first time, nothing new created.
        return ResponseEntity.ok().header("Idempotent-Replayed", "true").body(result.expense());
    }

    @GetMapping
    public PageResponse<ExpenseResponse> list(
            Principal principal,
            @RequestParam(name = "category", required = false) String category,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        return expenseService.list(userId(principal), category, page, size);
    }

    @GetMapping("/{id}")
    public ExpenseResponse get(Principal principal, @PathVariable("id") Long id) {
        return expenseService.get(userId(principal), id);
    }

    @PutMapping("/{id}")
    public ExpenseResponse update(Principal principal,
                                  @PathVariable("id") Long id,
                                  @Valid @RequestBody ExpenseUpdateRequest request) {
        return expenseService.update(userId(principal), id, request);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(Principal principal, @PathVariable("id") Long id) {
        expenseService.delete(userId(principal), id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/total")
    public TotalResponse total(Principal principal) {
        return new TotalResponse(expenseService.total(userId(principal)));
    }

    @GetMapping("/summary/categories")
    public List<CategoryTotal> categorySummary(Principal principal) {
        return expenseService.categoryTotals(userId(principal));
    }

    @PostMapping("/ask")
    public AskResponse ask(Principal principal, @Valid @RequestBody AskRequest request) {
        return new AskResponse(aiInsightService.answer(userId(principal), request.question()));
    }

    // With JWT auth the principal's name is the token's subject = the user's id (set in JwtService).
    private static Long userId(Principal principal) {
        return Long.valueOf(principal.getName());
    }
}
