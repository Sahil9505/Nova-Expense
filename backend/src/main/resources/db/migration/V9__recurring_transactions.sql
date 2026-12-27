-- Phase 4: Recurring transactions & idempotent occurrence tracking.

CREATE TABLE recurring_transactions (
    id            UUID           PRIMARY KEY,
    user_id       UUID           NOT NULL REFERENCES app_users (id) ON DELETE CASCADE,
    account_id    UUID           NOT NULL REFERENCES accounts (id) ON DELETE CASCADE,
    category_id   UUID           NOT NULL REFERENCES categories (id) ON DELETE RESTRICT,
    type          VARCHAR(16)    NOT NULL,
    amount        NUMERIC(19, 4) NOT NULL,
    currency      VARCHAR(8)     NOT NULL DEFAULT 'USD',
    merchant      VARCHAR(255),
    note          TEXT,
    frequency     VARCHAR(16)    NOT NULL,
    next_due_date DATE           NOT NULL,
    active        BOOLEAN        NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    updated_at    TIMESTAMPTZ    NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_recurring_user_due ON recurring_transactions (user_id, active, next_due_date);

CREATE TABLE recurring_occurrences (
    id             UUID        PRIMARY KEY,
    recurring_id   UUID        NOT NULL REFERENCES recurring_transactions (id) ON DELETE CASCADE,
    due_date       DATE        NOT NULL,
    status         VARCHAR(16) NOT NULL,
    transaction_id UUID        REFERENCES transactions (id) ON DELETE SET NULL,
    acted_at       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_recurring_occurrence UNIQUE (recurring_id, due_date)
);

CREATE INDEX idx_recurring_occurrences_recurring ON recurring_occurrences (recurring_id);
