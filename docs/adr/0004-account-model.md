# ADR-0004: Customer account model

- **Status:** Accepted (2026-12-14, with the Stage 2 schema; proposed 2026-12-11)
- **Date:** 2026-12-11

## Context

Stage 2 adds customer accounts (brief B1, B2) to account-service. Four
choices must be fixed before the schema exists, because changing them later
means a data migration:
- how currencies are represented;
- which account types exist;
- which statuses exist;
- how many accounts a user may hold.

Banking invariants (no floating-point money, one currency per transaction)
start here: an account's currency decides which postings it can accept in
Stage 3.

## Decision

1. **Currencies are reference data.**
   - Table: `currencies(code CHAR(3) PRIMARY KEY, minor_units SMALLINT NOT
     NULL, active BOOLEAN NOT NULL)`.
   - `code` is an ISO 4217 alphabetic code: CHECK `code ~ '^[A-Z]{3}$'` and
     `minor_units >= 0`.
   - Flyway seeds AED and USD, each with 2 minor units.
   - `accounts.currency` is a foreign key to `currencies(code)`.
   - Adding a currency is a data migration only: no code change.
   - A new account accepts only an **active** currency.
2. **Account type:** `CHECKING | SAVINGS` (brief B1).
   - `SYSTEM` is not an account-service type; system/cash accounts live in
     transaction-service ([ADR-0001](0001-service-boundaries.md)).
   - Stored as text with a CHECK constraint and mapped to a Java enum.
3. **Status:** `ACTIVE | FROZEN | CLOSED`.
   - All three are in the enum and the CHECK constraint now.
   - New accounts are ACTIVE.
   - Stage 2 has no endpoint that changes status.
   - CLOSED is final (accepted 2026-12-03).
4. **Uniqueness:** at most one non-CLOSED account per `(user_id, currency,
   type)`.
   - Enforced by the partial unique index
     `uq_accounts_owner_currency_type_open ... WHERE status <> 'CLOSED'`.
   - A violation, including the concurrent case, returns 409. It is
     translated the same way as `uq_users_email` (see `RegisterService`).
5. **Problem types** (accepted 2026-12-14 with B1). Errors that clients
   must tell apart get a stable `type` URI. The URI uses the `tag:` scheme
   (RFC 4151), as RFC 9457 §3.1.1 allows: it identifies the problem without
   promising a page at that address.
   - Format: `tag:engalaa12.github.io,2026:problems/<kebab-case-name>`.
   - The authority is the GitHub Pages domain of the EngAlaa12 account,
     dated 2026 as RFC 4151 requires.
   - A published value never changes. Other errors keep `about:blank`.
   - Catalogue: [`docs/api/problem-types.md`](../api/problem-types.md).
     Code: `common/error/ProblemTypes`.

**Details (accepted 2026-12-14 with the schema):**
- `accounts.user_id` is a foreign key to `users(id)` with `ON DELETE
  RESTRICT`. Both tables live in `account_db`, owned by the same service.
- The entity carries `@Version` (accepted 2026-12-03). It stays unused until
  a status change exists.

## Alternatives

- **Java enum + CHECK constraint for currency.**
  - Pros: no join, and the compiler knows every value.
  - Cons: adding a currency needs a code change, a CHECK migration and a
    redeploy, and per-currency data (minor units) ends up in code.
  - Rejected: currencies change as data, not as behavior.
- **No limit on accounts per user.**
  - Simplest option.
  - But idempotency is deferred to Stage 3, so a double-click or client retry
    on `POST /accounts` creates duplicate accounts.
  - Nothing bounds the number of rows per user.
- **Max-N accounts per user.**
  - Count-then-insert is racy without a lock or a counter row.
  - N would be an arbitrary product rule that we do not have.
  - Rejected for P0.
- **Full unique constraint (no partial predicate).** A user could never open
  a new CHECKING/AED account after closing one. Rejected.

## Consequences

- **Safe retries before Stage 3.** A repeated create gets 409, not a second
  account, even before idempotency keys exist.
- **FROZEN counts as open.** A user cannot create a replacement account of
  the same currency and type while one is frozen. This is intended.
- **Mapping check.** `CHAR(3)` must map cleanly under
  `spring.jpa.hibernate.ddl-auto: validate`; PR1 proves this with a test.
- **Two currency checks.**
  - An unknown or inactive currency returns 422 from a service-level lookup
    that also checks `active`.
  - The FK is only a backstop for existence: deactivating a currency does not
    affect existing accounts.
- **Stage 3 decision.** transaction-service will need currency minor units
  for postings. It could get them from its own copy of the reference data or
  through the [ADR-0002](0002-account-validation.md) call.
- **Owner index.** PostgreSQL does not index referencing columns
  automatically, and the partial unique index can serve only queries that
  exclude CLOSED rows. V3 therefore adds `ix_accounts_user_created` on
  `(user_id, created_at)`. It serves the `ON DELETE RESTRICT` check on
  `users` and the owner's account list ordered by `created_at`, which
  includes CLOSED accounts. The cost is one more index to maintain on each
  insert. No performance measurement was made.
- **Later status changes.** Closing (B4) and freezing (B5) must respect this
  index and `@Version`. They are designed together with the ledger (an
  ADR-0002 open item).

## References

- ISO 4217 currency codes: https://www.iso.org/iso-4217-currency-codes.html
- PostgreSQL partial indexes: https://www.postgresql.org/docs/17/indexes-partial.html
- [ADR-0001](0001-service-boundaries.md), [ADR-0002](0002-account-validation.md),
  [ADR-0003](0003-api-errors.md)
- Project brief: [`docs/context/p0-brief.md`](../context/p0-brief.md) B1, B2, B5, §8
- Feature spec: [`docs/features/stage2-accounts.md`](../features/stage2-accounts.md)
