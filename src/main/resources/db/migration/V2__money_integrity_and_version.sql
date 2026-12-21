-- V2: money as DECIMAL, NOT NULL integrity, optimistic-locking version column.

-- Repair rows the old code could have left incomplete (e.g. PUT with a null amount).
UPDATE expenses SET title    = 'Untitled'      WHERE title IS NULL OR TRIM(title) = '';
UPDATE expenses SET category = 'Uncategorized' WHERE category IS NULL OR TRIM(category) = '';
UPDATE expenses SET `date`   = CURRENT_DATE    WHERE `date` IS NULL;
UPDATE expenses SET amount   = 0               WHERE amount IS NULL;

ALTER TABLE expenses
    MODIFY COLUMN title    VARCHAR(255)  NOT NULL,
    MODIFY COLUMN category VARCHAR(100)  NOT NULL,
    MODIFY COLUMN amount   DECIMAL(12,2) NOT NULL,
    MODIFY COLUMN `date`   DATE          NOT NULL,
    ADD COLUMN version BIGINT NOT NULL DEFAULT 0,
    ADD CONSTRAINT chk_expenses_amount_non_negative CHECK (amount >= 0);
