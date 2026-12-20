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
import java.util.List;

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
    public ResponseEntity<ExpenseResponse> create(@Valid @RequestBody ExpenseRequest request) {
        ExpenseResponse created = expenseService.create(request);
        return ResponseEntity.created(URI.create("/api/expenses/" + created.id())).body(created);
    }

    @GetMapping
    public PageResponse<ExpenseResponse> list(
            @RequestParam(name = "category", required = false) String category,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        return expenseService.list(category, page, size);
    }

    @GetMapping("/{id}")
    public ExpenseResponse get(@PathVariable("id") Long id) {
        return expenseService.get(id);
    }

    @PutMapping("/{id}")
    public ExpenseResponse update(@PathVariable("id") Long id,
                                  @Valid @RequestBody ExpenseUpdateRequest request) {
        return expenseService.update(id, request);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable("id") Long id) {
        expenseService.delete(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/total")
    public TotalResponse total() {
        return new TotalResponse(expenseService.total());
    }

    @GetMapping("/summary/categories")
    public List<CategoryTotal> categorySummary() {
        return expenseService.categoryTotals();
    }

    @PostMapping("/ask")
    public AskResponse ask(@Valid @RequestBody AskRequest request) {
        return new AskResponse(aiInsightService.answer(request.question()));
    }
}
