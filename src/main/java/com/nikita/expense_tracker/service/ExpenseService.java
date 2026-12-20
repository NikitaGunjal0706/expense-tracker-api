package com.nikita.expense_tracker.service;

import com.nikita.expense_tracker.dto.CategoryTotal;
import com.nikita.expense_tracker.dto.ExpenseRequest;
import com.nikita.expense_tracker.dto.ExpenseResponse;
import com.nikita.expense_tracker.dto.ExpenseUpdateRequest;
import com.nikita.expense_tracker.dto.PageResponse;
import com.nikita.expense_tracker.exception.ConflictException;
import com.nikita.expense_tracker.exception.ResourceNotFoundException;
import com.nikita.expense_tracker.model.Expense;
import com.nikita.expense_tracker.repository.ExpenseRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

@Service
public class ExpenseService {

    static final String DEFAULT_CATEGORY = "Uncategorized";
    static final int MAX_PAGE_SIZE = 100;

    private static final Sort NEWEST_FIRST =
            Sort.by(Sort.Direction.DESC, "date").and(Sort.by(Sort.Direction.DESC, "id"));

    private final ExpenseRepository expenseRepository;

    public ExpenseService(ExpenseRepository expenseRepository) {
        this.expenseRepository = expenseRepository;
    }

    @Transactional
    public ExpenseResponse create(ExpenseRequest request) {
        Expense expense = new Expense(
                request.title().trim(),
                money(request.amount()),
                normalizeCategory(request.category()),
                request.date() != null ? request.date() : LocalDate.now());
        return ExpenseResponse.from(expenseRepository.save(expense));
    }

    @Transactional(readOnly = true)
    public PageResponse<ExpenseResponse> list(String category, int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        Pageable pageable = PageRequest.of(safePage, safeSize, NEWEST_FIRST);

        Page<Expense> result = (category == null || category.isBlank())
                ? expenseRepository.findAll(pageable)
                : expenseRepository.findByCategory(category.trim(), pageable);
        return PageResponse.from(result, ExpenseResponse::from);
    }

    @Transactional(readOnly = true)
    public ExpenseResponse get(Long id) {
        return ExpenseResponse.from(findOrThrow(id));
    }

    @Transactional
    public ExpenseResponse update(Long id, ExpenseUpdateRequest request) {
        Expense existing = findOrThrow(id);

        // Optimistic locking: the client edited version N. If the row is no longer at N,
        // somebody else changed it, so refuse instead of silently overwriting their work.
        if (!Objects.equals(existing.getVersion(), request.version())) {
            throw new ConflictException("Expense " + id + " was modified by someone else");
        }

        existing.setTitle(request.title().trim());
        existing.setAmount(money(request.amount()));
        existing.setCategory(normalizeCategory(request.category()));
        existing.setDate(request.date() != null ? request.date() : existing.getDate());
        return ExpenseResponse.from(expenseRepository.saveAndFlush(existing));
    }

    @Transactional
    public void delete(Long id) {
        if (!expenseRepository.existsById(id)) {
            throw new ResourceNotFoundException("Expense not found with id: " + id);
        }
        expenseRepository.deleteById(id);
    }

    @Transactional(readOnly = true)
    public BigDecimal total() {
        BigDecimal sum = expenseRepository.sumAmount();
        return sum != null ? sum : BigDecimal.ZERO.setScale(2);
    }

    @Transactional(readOnly = true)
    public List<CategoryTotal> categoryTotals() {
        return expenseRepository.totalsByCategory();
    }

    @Transactional(readOnly = true)
    public List<ExpenseResponse> recent(int limit) {
        int safeLimit = Math.min(Math.max(limit, 1), MAX_PAGE_SIZE);
        return expenseRepository.findAll(PageRequest.of(0, safeLimit, NEWEST_FIRST))
                .getContent().stream().map(ExpenseResponse::from).toList();
    }

    private Expense findOrThrow(Long id) {
        return expenseRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Expense not found with id: " + id));
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    private static String normalizeCategory(String category) {
        return (category == null || category.isBlank()) ? DEFAULT_CATEGORY : category.trim();
    }
}
