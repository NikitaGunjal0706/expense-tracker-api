package com.nikita.expense_tracker.service;

import com.nikita.expense_tracker.dto.ExpenseRequest;
import com.nikita.expense_tracker.dto.ExpenseResponse;
import com.nikita.expense_tracker.dto.ExpenseUpdateRequest;
import com.nikita.expense_tracker.exception.BadRequestException;
import com.nikita.expense_tracker.exception.ConflictException;
import com.nikita.expense_tracker.exception.ResourceNotFoundException;
import com.nikita.expense_tracker.model.Expense;
import com.nikita.expense_tracker.repository.ExpenseRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ExpenseServiceTest {

    private static final long USER = 1L;
    private static final String KEY = "retry-key-0001";

    @Mock
    private ExpenseRepository repository;

    @Mock
    private PlatformTransactionManager transactionManager;

    private ExpenseService service;

    @BeforeEach
    void setUp() {
        service = new ExpenseService(repository, transactionManager);
    }

    // ---------- create ----------

    @Test
    void create_blankCategoryAndMissingDate_getDefaults() {
        when(repository.save(any(Expense.class))).thenAnswer(inv -> inv.getArgument(0));

        ExpenseResponse saved = service.create(USER, null,
                new ExpenseRequest("  Lunch  ", new BigDecimal("120.5"), "   ", null)).expense();

        assertThat(saved.title()).isEqualTo("Lunch");
        assertThat(saved.category()).isEqualTo("Uncategorized");
        assertThat(saved.date()).isEqualTo(LocalDate.now());
        assertThat(saved.amount()).isEqualByComparingTo("120.50");
        assertThat(saved.amount().scale()).isEqualTo(2);
    }

    @Test
    void create_storesTheCallersUserIdOnTheRow() {
        when(repository.save(any(Expense.class))).thenAnswer(inv -> inv.getArgument(0));

        service.create(42L, null, new ExpenseRequest("Tea", BigDecimal.TEN, null, null));

        ArgumentCaptor<Expense> captor = ArgumentCaptor.forClass(Expense.class);
        verify(repository).save(captor.capture());
        assertThat(captor.getValue().getUserId()).isEqualTo(42L);
    }

    @Test
    void create_malformedIdempotencyKey_isRejected() {
        assertThatThrownBy(() -> service.create(USER, "short",
                new ExpenseRequest("Tea", BigDecimal.TEN, null, null)))
                .isInstanceOf(BadRequestException.class);
        verify(repository, never()).save(any(Expense.class));
    }

    @Test
    void create_retryWithSameKeyAndSameBody_returnsOriginalAndInsertsNothing() {
        Expense original = expense(7L, 0L, KEY);
        when(repository.findByUserIdAndIdempotencyKey(USER, KEY)).thenReturn(Optional.of(original));

        ExpenseService.CreateResult result = service.create(USER, KEY,
                new ExpenseRequest("Old", new BigDecimal("5.00"), "Food", null));

        assertThat(result.created()).isFalse();
        assertThat(result.expense().id()).isEqualTo(7L);
        verify(repository, never()).save(any(Expense.class));
    }

    @Test
    void create_sameKeyButDifferentBody_isAConflict() {
        when(repository.findByUserIdAndIdempotencyKey(USER, KEY)).thenReturn(Optional.of(expense(7L, 0L, KEY)));

        assertThatThrownBy(() -> service.create(USER, KEY,
                new ExpenseRequest("Something else", new BigDecimal("999.00"), "Food", null)))
                .isInstanceOf(ConflictException.class);
        verify(repository, never()).save(any(Expense.class));
    }

    @Test
    void create_twoIdenticalRequestsRace_loserGetsTheWinnersResult() {
        Expense winner = expense(7L, 0L, KEY);
        // first look: nothing there yet; our insert then hits the unique key; second look: the winner's row
        when(repository.findByUserIdAndIdempotencyKey(USER, KEY))
                .thenReturn(Optional.empty(), Optional.of(winner));
        when(repository.save(any(Expense.class))).thenThrow(new DataIntegrityViolationException("duplicate key"));

        ExpenseService.CreateResult result = service.create(USER, KEY,
                new ExpenseRequest("Old", new BigDecimal("5.00"), "Food", null));

        assertThat(result.created()).isFalse();
        assertThat(result.expense().id()).isEqualTo(7L);
    }

    @Test
    void create_lostALockRaceToAnIdenticalRequest_alsoGetsTheWinnersResult() {
        Expense winner = expense(7L, 0L, KEY);
        when(repository.findByUserIdAndIdempotencyKey(USER, KEY))
                .thenReturn(Optional.empty(), Optional.of(winner));
        when(repository.save(any(Expense.class))).thenThrow(new CannotAcquireLockException("deadlock"));

        ExpenseService.CreateResult result = service.create(USER, KEY,
                new ExpenseRequest("Old", new BigDecimal("5.00"), "Food", null));

        assertThat(result.created()).isFalse();
        assertThat(result.expense().id()).isEqualTo(7L);
    }

    // ---------- ownership ----------

    @Test
    void get_anotherUsersExpense_looksLikeNotFound() {
        when(repository.findByIdAndUserId(7L, 2L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.get(2L, 7L)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void delete_notOwnedOrMissing_throwsNotFound() {
        when(repository.deleteByIdAndUserId(99L, USER)).thenReturn(0L);

        assertThatThrownBy(() -> service.delete(USER, 99L)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void delete_owned_succeeds() {
        when(repository.deleteByIdAndUserId(7L, USER)).thenReturn(1L);

        service.delete(USER, 7L);

        verify(repository).deleteByIdAndUserId(7L, USER);
    }

    // ---------- update / optimistic locking ----------

    @Test
    void update_staleVersion_throwsConflictAndDoesNotSave() {
        when(repository.findByIdAndUserId(7L, USER)).thenReturn(Optional.of(expense(7L, 3L, null)));

        ExpenseUpdateRequest stale = new ExpenseUpdateRequest("Tea", new BigDecimal("10.00"), "Food", null, 2L);

        assertThatThrownBy(() -> service.update(USER, 7L, stale)).isInstanceOf(ConflictException.class);
        verify(repository, never()).saveAndFlush(any(Expense.class));
    }

    @Test
    void update_matchingVersion_updatesFields() {
        when(repository.findByIdAndUserId(7L, USER)).thenReturn(Optional.of(expense(7L, 3L, null)));
        when(repository.saveAndFlush(any(Expense.class))).thenAnswer(inv -> inv.getArgument(0));

        ExpenseResponse updated = service.update(USER, 7L,
                new ExpenseUpdateRequest("Coffee", new BigDecimal("99.999"), " Drinks ", null, 3L));

        assertThat(updated.title()).isEqualTo("Coffee");
        assertThat(updated.category()).isEqualTo("Drinks");
        assertThat(updated.amount()).isEqualByComparingTo("100.00");
        assertThat(updated.date()).isEqualTo(LocalDate.of(2026, 1, 15));
    }

    @Test
    void update_missingExpense_throwsNotFound() {
        when(repository.findByIdAndUserId(99L, USER)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.update(USER, 99L,
                new ExpenseUpdateRequest("x", BigDecimal.ONE, null, null, 0L)))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    // ---------- totals / paging ----------

    @Test
    void total_noExpenses_returnsZeroNotNull() {
        when(repository.sumAmountByUserId(USER)).thenReturn(null);

        assertThat(service.total(USER)).isEqualByComparingTo("0");
    }

    @Test
    void list_hugePageSize_isCappedAt100() {
        when(repository.findByUserId(eq(USER), any(Pageable.class))).thenReturn(Page.empty());

        service.list(USER, null, 0, 1_000_000);

        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(repository).findByUserId(eq(USER), captor.capture());
        assertThat(captor.getValue().getPageSize()).isEqualTo(100);
    }

    @Test
    void list_withCategory_usesTheCategoryQueryScopedToTheUser() {
        when(repository.findByUserIdAndCategory(eq(USER), eq("Food"), any(Pageable.class))).thenReturn(Page.empty());

        service.list(USER, " Food ", 0, 20);

        verify(repository).findByUserIdAndCategory(eq(USER), eq("Food"), any(Pageable.class));
    }

    private static Expense expense(long id, long version, String key) {
        Expense e = new Expense(USER, "Old", new BigDecimal("5.00"), "Food", LocalDate.of(2026, 1, 15), key);
        ReflectionTestUtils.setField(e, "id", id);
        ReflectionTestUtils.setField(e, "version", version);
        return e;
    }
}
