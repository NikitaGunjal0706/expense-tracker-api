package com.nikita.expense_tracker.service;

import com.nikita.expense_tracker.dto.ExpenseRequest;
import com.nikita.expense_tracker.dto.ExpenseResponse;
import com.nikita.expense_tracker.dto.ExpenseUpdateRequest;
import com.nikita.expense_tracker.exception.ConflictException;
import com.nikita.expense_tracker.exception.ResourceNotFoundException;
import com.nikita.expense_tracker.model.Expense;
import com.nikita.expense_tracker.repository.ExpenseRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ExpenseServiceTest {

    @Mock
    private ExpenseRepository repository;

    @InjectMocks
    private ExpenseService service;

    @Test
    void create_blankCategoryAndMissingDate_getDefaults() {
        when(repository.save(any(Expense.class))).thenAnswer(inv -> inv.getArgument(0));

        ExpenseResponse saved = service.create(new ExpenseRequest("  Lunch  ", new BigDecimal("120.5"), "   ", null));

        assertThat(saved.title()).isEqualTo("Lunch");
        assertThat(saved.category()).isEqualTo("Uncategorized");
        assertThat(saved.date()).isEqualTo(LocalDate.now());
        assertThat(saved.amount()).isEqualByComparingTo("120.50");
        assertThat(saved.amount().scale()).isEqualTo(2);
    }

    @Test
    void update_staleVersion_throwsConflictAndDoesNotSave() {
        Expense existing = expenseWithVersion(3L);
        when(repository.findById(7L)).thenReturn(Optional.of(existing));

        ExpenseUpdateRequest stale = new ExpenseUpdateRequest("Tea", new BigDecimal("10.00"), "Food", null, 2L);

        assertThatThrownBy(() -> service.update(7L, stale)).isInstanceOf(ConflictException.class);
        verify(repository, never()).saveAndFlush(any(Expense.class));
    }

    @Test
    void update_matchingVersion_updatesFields() {
        Expense existing = expenseWithVersion(3L);
        when(repository.findById(7L)).thenReturn(Optional.of(existing));
        when(repository.saveAndFlush(any(Expense.class))).thenAnswer(inv -> inv.getArgument(0));

        ExpenseResponse updated = service.update(7L,
                new ExpenseUpdateRequest("Coffee", new BigDecimal("99.999"), " Drinks ", null, 3L));

        assertThat(updated.title()).isEqualTo("Coffee");
        assertThat(updated.category()).isEqualTo("Drinks");
        assertThat(updated.amount()).isEqualByComparingTo("100.00");
        // date not supplied -> keeps the existing one
        assertThat(updated.date()).isEqualTo(LocalDate.of(2026, 1, 15));
    }

    @Test
    void update_missingExpense_throwsNotFound() {
        when(repository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.update(99L,
                new ExpenseUpdateRequest("x", BigDecimal.ONE, null, null, 0L)))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void delete_missingExpense_throwsNotFoundInsteadOfPretendingToDelete() {
        when(repository.existsById(99L)).thenReturn(false);

        assertThatThrownBy(() -> service.delete(99L)).isInstanceOf(ResourceNotFoundException.class);
        verify(repository, never()).deleteById(any());
    }

    @Test
    void total_emptyTable_returnsZeroNotNull() {
        when(repository.sumAmount()).thenReturn(null);

        assertThat(service.total()).isEqualByComparingTo("0");
    }

    @Test
    void list_hugePageSize_isCappedAt100() {
        when(repository.findAll(any(Pageable.class))).thenReturn(Page.empty());

        service.list(null, 0, 1_000_000);

        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(repository).findAll(captor.capture());
        assertThat(captor.getValue().getPageSize()).isEqualTo(100);
    }

    private static Expense expenseWithVersion(long version) {
        Expense e = new Expense("Old", new BigDecimal("5.00"), "Food", LocalDate.of(2026, 1, 15));
        ReflectionTestUtils.setField(e, "id", 7L);
        ReflectionTestUtils.setField(e, "version", version);
        return e;
    }
}
