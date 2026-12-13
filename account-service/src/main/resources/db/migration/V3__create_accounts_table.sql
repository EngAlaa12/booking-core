-- Customer accounts (ADR-0004). Owned by account-service, in the same database as users.
-- No balance column: balances are derived from the ledger in transaction-service (Stage 3).
CREATE TABLE accounts
(
    id         UUID PRIMARY KEY,
    user_id    UUID                     NOT NULL,
    type       VARCHAR(20)              NOT NULL,
    currency   CHAR(3)                  NOT NULL,
    status     VARCHAR(20)              NOT NULL DEFAULT 'ACTIVE',
    version    BIGINT                   NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    -- A user who owns accounts cannot be deleted; accounts are never orphaned.
    CONSTRAINT fk_accounts_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE RESTRICT,
    -- Backstop for existence only. Whether a currency is *active* is checked by the service,
    -- so deactivating a currency does not affect accounts that already use it.
    CONSTRAINT fk_accounts_currency FOREIGN KEY (currency) REFERENCES currencies (code) ON DELETE RESTRICT,
    -- SYSTEM is deliberately absent: system/cash accounts live in transaction-service (ADR-0001).
    CONSTRAINT ck_accounts_type CHECK (type IN ('CHECKING', 'SAVINGS')),
    CONSTRAINT ck_accounts_status CHECK (status IN ('ACTIVE', 'FROZEN', 'CLOSED'))
);

-- LEARN(stage2): a partial unique index enforces "at most one open account" in the database, race-free.
-- At most one non-CLOSED account per (user_id, currency, type) (ADR-0004 decision 4). The predicate
-- names the one status that frees the slot, so FROZEN and any status added later count as open
-- (fail-safe). The service translates a violation of this exact name into 409.
CREATE UNIQUE INDEX uq_accounts_owner_currency_type_open
    ON accounts (user_id, currency, type)
    WHERE status <> 'CLOSED';

-- PostgreSQL does not index referencing columns automatically. This one serves the users FK
-- check (ON DELETE RESTRICT scans accounts by user_id) and the owner's list ordered by created_at,
-- which includes CLOSED accounts and so cannot use the partial index above.
CREATE INDEX ix_accounts_user_created ON accounts (user_id, created_at);
