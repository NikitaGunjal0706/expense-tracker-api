package com.nikita.expense_tracker.repository;

import com.nikita.expense_tracker.dto.CategoryTotal;
import com.nikita.expense_tracker.model.Expense;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;

@Repository
public interface ExpenseRepository extends JpaRepository<Expense, Long> {

    // Plain equality: MySQL's default collation (utf8mb4_0900_ai_ci) is already
    // case-insensitive, so "food" matches "Food" AND an index on category stays usable.
    // (The old findByCategoryIgnoreCase wrapped the column in upper(), which forces a full scan.)
    Page<Expense> findByCategory(String category, Pageable pageable);

    // One SQL SUM instead of loading every row into Java. Returns null when the table is empty.
    @Query("select sum(e.amount) from Expense e")
    BigDecimal sumAmount();

    @Query("""
            select new com.nikita.expense_tracker.dto.CategoryTotal(e.category, sum(e.amount), count(e))
            from Expense e
            group by e.category
            order by sum(e.amount) desc
            """)
    List<CategoryTotal> totalsByCategory();
}
