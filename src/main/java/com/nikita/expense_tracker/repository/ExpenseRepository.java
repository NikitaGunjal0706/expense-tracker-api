package com.nikita.expense_tracker.repository;

import com.nikita.expense_tracker.dto.CategoryTotal;
import com.nikita.expense_tracker.dto.MonthlyCategoryTotal;
import com.nikita.expense_tracker.model.Expense;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Every method takes the owner's userId. There is deliberately no "find by id only" method,
 * so a forgotten filter cannot leak another user's data.
 */
@Repository
public interface ExpenseRepository extends JpaRepository<Expense, Long> {

    Page<Expense> findByUserId(Long userId, Pageable pageable);

    // Plain equality: MySQL's default collation (utf8mb4_0900_ai_ci) is already case-insensitive,
    // so "food" matches "Food" AND the (user_id, category, date) index stays usable.
    Page<Expense> findByUserIdAndCategory(Long userId, String category, Pageable pageable);

    Optional<Expense> findByIdAndUserId(Long id, Long userId);

    Optional<Expense> findByUserIdAndIdempotencyKey(Long userId, String idempotencyKey);

    // Returns how many rows were deleted (0 = not yours or not there).
    long deleteByIdAndUserId(Long id, Long userId);

    // One SQL SUM instead of loading every row into Java. Null when the user has no expenses.
    @Query("select sum(e.amount) from Expense e where e.userId = :userId")
    BigDecimal sumAmountByUserId(@Param("userId") Long userId);

    @Query("""
            select new com.nikita.expense_tracker.dto.CategoryTotal(e.category, sum(e.amount), count(e))
            from Expense e
            where e.userId = :userId
            group by e.category
            order by sum(e.amount) desc
            """)
    List<CategoryTotal> totalsByCategory(@Param("userId") Long userId);

    // Monthly totals per category since a date: a handful of rows, computed by MySQL (GROUP BY).
    @Query("""
            select new com.nikita.expense_tracker.dto.MonthlyCategoryTotal(
                year(e.date), month(e.date), e.category, sum(e.amount))
            from Expense e
            where e.userId = :userId and e.date >= :from
            group by year(e.date), month(e.date), e.category
            """)
    List<MonthlyCategoryTotal> monthlyCategoryTotals(@Param("userId") Long userId, @Param("from") LocalDate from);
}
