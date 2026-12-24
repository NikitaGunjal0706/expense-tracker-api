package com.nikita.expense_tracker.service;

import com.nikita.expense_tracker.dto.CategoryTotal;
import com.nikita.expense_tracker.dto.ExpenseRequest;
import com.nikita.expense_tracker.dto.ExpenseResponse;
import com.nikita.expense_tracker.dto.ExpenseUpdateRequest;
import com.nikita.expense_tracker.dto.MonthlyCategoryTotal;
import com.nikita.expense_tracker.dto.PageResponse;
import com.nikita.expense_tracker.exception.BadRequestException;
import com.nikita.expense_tracker.exception.ConflictException;
import com.nikita.expense_tracker.exception.ResourceNotFoundException;
import com.nikita.expense_tracker.model.Expense;
import com.nikita.expense_tracker.repository.ExpenseRepository;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/** Every method takes the caller's userId and only ever touches that user's rows. */
@Service
public class ExpenseService {

    /** created = false means "this was a retry of an earlier request; here is the original result". */
    public record CreateResult(ExpenseResponse expense, boolean created) {
    }

    static final String DEFAULT_CATEGORY = "Uncategorized";
    static final int MAX_PAGE_SIZE = 100;
    private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("^[A-Za-z0-9_-]{8,64}$");

    private static final Sort NEWEST_FIRST =
            Sort.by(Sort.Direction.DESC, "date").and(Sort.by(Sort.Direction.DESC, "id"));

    private final ExpenseRepository expenseRepository;
    private final TransactionTemplate tx;

    public ExpenseService(ExpenseRepository expenseRepository, PlatformTransactionManager transactionManager) {
        this.expenseRepository = expenseRepository;
        this.tx = new TransactionTemplate(transactionManager);
    }

    /**
     * Creates an expense. If an Idempotency-Key is sent, the same key from the same user can create
     * at most ONE expense: a retried request gets the original result back instead of a duplicate.
     * Not @Transactional on purpose: when two identical requests race, the database's unique key makes
     * one insert fail, and we must be outside the failed transaction to read the winner afterwards.
     */
    public CreateResult create(Long userId, String idempotencyKey, ExpenseRequest request) {
        if (idempotencyKey == null) {
            return new CreateResult(insert(userId, null, request), true);
        }
        if (!IDEMPOTENCY_KEY.matcher(idempotencyKey).matches()) {
            throw new BadRequestException(
                    "Idempotency-Key must be 8-64 characters: letters, digits, '-' or '_'");
        }

        Optional<Expense> existing = expenseRepository.findByUserIdAndIdempotencyKey(userId, idempotencyKey);
        if (existing.isPresent()) {
            return replay(existing.get(), request);
        }
        try {
            return new CreateResult(insert(userId, idempotencyKey, request), true);
        } catch (DataIntegrityViolationException | ConcurrencyFailureException raceLost) {
            // Either the unique key rejected our insert, or MySQL picked us as a lock/deadlock loser.
            // In both cases the other identical request is (about to be) committed: return its result.
            Expense winner = findWinner(userId, idempotencyKey).orElseThrow(() -> raceLost);
            return replay(winner, request);
        }
    }

    @Transactional(readOnly = true)
    public PageResponse<ExpenseResponse> list(Long userId, String category, int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        Pageable pageable = PageRequest.of(safePage, safeSize, NEWEST_FIRST);

        Page<Expense> result = (category == null || category.isBlank())
                ? expenseRepository.findByUserId(userId, pageable)
                : expenseRepository.findByUserIdAndCategory(userId, category.trim(), pageable);
        return PageResponse.from(result, ExpenseResponse::from);
    }

    @Transactional(readOnly = true)
    public ExpenseResponse get(Long userId, Long id) {
        return ExpenseResponse.from(findOwnedOrThrow(userId, id));
    }

    @Transactional
    public ExpenseResponse update(Long userId, Long id, ExpenseUpdateRequest request) {
        Expense existing = findOwnedOrThrow(userId, id);

        // Optimistic locking: the client edited version N. If the row is no longer at N,
        // somebody else changed it, so refuse instead of silently overwriting their work.
        if (!Objects.equals(existing.getVersion(), request.version())) {
            throw new ConflictException("Expense " + id + " was modified by someone else. Reload it and try again.");
        }

        existing.setTitle(request.title().trim());
        existing.setAmount(money(request.amount()));
        existing.setCategory(normalizeCategory(request.category()));
        existing.setDate(request.date() != null ? request.date() : existing.getDate());
        return ExpenseResponse.from(expenseRepository.saveAndFlush(existing));
    }

    @Transactional
    public void delete(Long userId, Long id) {
        // Someone else's expense and a missing expense look identical: 404 (no information leak).
        if (expenseRepository.deleteByIdAndUserId(id, userId) == 0) {
            throw new ResourceNotFoundException("Expense not found with id: " + id);
        }
    }

    @Transactional(readOnly = true)
    public BigDecimal total(Long userId) {
        BigDecimal sum = expenseRepository.sumAmountByUserId(userId);
        return sum != null ? sum : BigDecimal.ZERO.setScale(2);
    }

    @Transactional(readOnly = true)
    public List<CategoryTotal> categoryTotals(Long userId) {
        return expenseRepository.totalsByCategory(userId);
    }

    @Transactional(readOnly = true)
    public List<MonthlyCategoryTotal> monthlyCategoryTotals(Long userId, LocalDate from) {
        return expenseRepository.monthlyCategoryTotals(userId, from);
    }

    @Transactional(readOnly = true)
    public List<ExpenseResponse> recent(Long userId, int limit) {
        int safeLimit = Math.min(Math.max(limit, 1), MAX_PAGE_SIZE);
        return expenseRepository.findByUserId(userId, PageRequest.of(0, safeLimit, NEWEST_FIRST))
                .getContent().stream().map(ExpenseResponse::from).toList();
    }

    private ExpenseResponse insert(Long userId, String idempotencyKey, ExpenseRequest request) {
        return tx.execute(status -> {
            Expense expense = new Expense(
                    userId,
                    request.title().trim(),
                    money(request.amount()),
                    normalizeCategory(request.category()),
                    request.date() != null ? request.date() : LocalDate.now(),
                    idempotencyKey);
            return ExpenseResponse.from(expenseRepository.save(expense));
        });
    }

    // The winner's transaction may still be committing, so look a few times before giving up.
    private Optional<Expense> findWinner(Long userId, String idempotencyKey) {
        for (int attempt = 0; attempt < 3; attempt++) {
            Optional<Expense> found = expenseRepository.findByUserIdAndIdempotencyKey(userId, idempotencyKey);
            if (found.isPresent()) {
                return found;
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return Optional.empty();
    }

    private CreateResult replay(Expense original, ExpenseRequest request) {
        if (!sameRequest(original, request)) {
            throw new ConflictException("This Idempotency-Key was already used for a different expense");
        }
        return new CreateResult(ExpenseResponse.from(original), false);
    }

    private static boolean sameRequest(Expense e, ExpenseRequest r) {
        return e.getTitle().equals(r.title().trim())
                && e.getAmount().compareTo(money(r.amount())) == 0
                && e.getCategory().equals(normalizeCategory(r.category()))
                && (r.date() == null || e.getDate().equals(r.date()));
    }

    private Expense findOwnedOrThrow(Long userId, Long id) {
        return expenseRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Expense not found with id: " + id));
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    private static String normalizeCategory(String category) {
        return (category == null || category.isBlank()) ? DEFAULT_CATEGORY : category.trim();
    }
}
