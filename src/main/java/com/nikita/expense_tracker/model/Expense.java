package com.nikita.expense_tracker.model;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Table(name = "expenses")
public class Expense {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Owner. Every query filters on this, so one user can never see or touch another user's rows.
    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    @Column(nullable = false)
    private String title;

    // DECIMAL(12,2) in MySQL. Never use floating point (double) for money.
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, length = 100)
    private String category;

    @Column(name = "date", nullable = false)
    private LocalDate date;

    // Optional client-supplied key that makes a retried POST safe (unique per user in the database).
    @Column(name = "idempotency_key", length = 64, updatable = false)
    private String idempotencyKey;

    // Optimistic locking: Hibernate bumps this on every update and refuses
    // to save if someone else changed the row in the meantime.
    @Version
    private Long version;

    protected Expense() {
        // required by JPA
    }

    public Expense(Long userId, String title, BigDecimal amount, String category,
                   LocalDate date, String idempotencyKey) {
        this.userId = userId;
        this.title = title;
        this.amount = amount;
        this.category = category;
        this.date = date;
        this.idempotencyKey = idempotencyKey;
    }

    public Long getId() { return id; }
    public Long getUserId() { return userId; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }

    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }

    public LocalDate getDate() { return date; }
    public void setDate(LocalDate date) { this.date = date; }

    public String getIdempotencyKey() { return idempotencyKey; }

    public Long getVersion() { return version; }
}
