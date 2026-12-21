-- V3: user accounts, per-user ownership of expenses, idempotency keys, composite indexes.

CREATE TABLE users (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    email         VARCHAR(254) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    created_at    DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    CONSTRAINT uk_users_email UNIQUE (email)
);

-- Expenses that existed before accounts did are parked under a DISABLED placeholder user
-- (its password hash is not a valid BCrypt hash, so nobody can ever log in as it).
-- Nothing is deleted. On a brand-new database this inserts nothing.
INSERT INTO users (email, password_hash)
SELECT 'legacy-data@expense-tracker.invalid', '!disabled'
FROM DUAL
WHERE EXISTS (SELECT 1 FROM expenses);

ALTER TABLE expenses
    ADD COLUMN user_id         BIGINT      NULL,
    ADD COLUMN idempotency_key VARCHAR(64) NULL;

UPDATE expenses
SET user_id = (SELECT id FROM users WHERE email = 'legacy-data@expense-tracker.invalid')
WHERE user_id IS NULL;

ALTER TABLE expenses MODIFY COLUMN user_id BIGINT NOT NULL;

-- One key per user can create at most one expense (NULL keys are allowed many times).
ALTER TABLE expenses ADD CONSTRAINT uk_expenses_user_idempotency UNIQUE (user_id, idempotency_key);

-- "My expenses, newest first" and "my expenses in category X, newest first".
ALTER TABLE expenses ADD INDEX idx_expenses_user_date (user_id, `date`);
ALTER TABLE expenses ADD INDEX idx_expenses_user_category_date (user_id, category, `date`);

ALTER TABLE expenses
    ADD CONSTRAINT fk_expenses_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE;
