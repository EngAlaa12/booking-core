# Stage 2 – Accounts (B1, B2): feature spec

- **Status:** Implemented on `feature/stage2-accounts` (2026-12-14), in
  review. One branch and one PR, one commit per step: schema, B1, B2. Section
  6 keeps the original PR split for reference. Design is in
  [ADR-0004](../adr/0004-account-model.md) and
  [ADR-0005](../adr/0005-user-status-recheck.md), both Accepted. PR0 (#17)
  is in #22.
- **Date:** 2026-12-11
- **Service:** account-service. All endpoints are under `/api/v1/accounts`
  and require a Bearer token.

## 1. Scope

**In scope:**
- B1: create a CHECKING or SAVINGS account for the authenticated user.
- B2: list the user's own accounts and fetch one account's details.
- The ACTIVE-user re-check these endpoints depend on (issue #17).

**Out of scope:**
- balance (B3);
- closing an account (B4);
- a freeze endpoint (B5);
- `Idempotency-Key` handling (Stage 3);
- account events and the outbox;
- gateway routing.

## 2. Contract

**Response body:** `id`, `type`, `currency`, `status`, `createdAt`. The body
never includes `ownerId` or `version`.

```json
{
  "id": "7d0c3f4e-4c1e-4a57-9f7e-2a1d1c7b9e10",
  "type": "CHECKING",
  "currency": "AED",
  "status": "ACTIVE",
  "createdAt": "2026-12-11T10:15:30Z"
}
```

**Errors** are RFC 9457 problem details ([ADR-0003](../adr/0003-api-errors.md)).
Two errors have stable `type` values. RFC 9457 §3.1.1 allows `tag:` URIs for
type identifiers that are not meant to be dereferenced.

| Problem | `type` |
|---|---|
| Duplicate open account | `tag:engalaa12.github.io,2026:problems/duplicate-account` |
| Unknown or inactive currency | `tag:engalaa12.github.io,2026:problems/unsupported-currency` |

All other errors keep `about:blank`. ASSUMPTION: the tagging authority
`engalaa12.github.io` is the GitHub Pages domain assigned to the EngAlaa12
account.

## 3. Acceptance criteria

### POST /api/v1/accounts

Request body: `{"type": "CHECKING", "currency": "AED"}`

- **Success.** A valid request from an ACTIVE user returns **201** with
  `Location: /api/v1/accounts/{id}`. The body has the shape above, with
  `status` = `ACTIVE`.
- **400 with `errors[]`.**
  - `type` or `currency` is missing or null.
  - `currency` does not match `^[A-Z]{3}$`, for example `"aed"`, `"US"` or
    `"12$"`. Codes are not upper-cased for the caller.
  - `type` is not the string `CHECKING` or `SAVINGS` (for example
    `"SYSTEM"`, `1` or `{}`). Numbers are never read as enum positions
    (`fail-on-numbers-for-enums`, found in review 2026-12-14). Enum
    binding fails before validation runs, so `GlobalExceptionHandler`
    reports it in the same shape: `{"field": "type", "message": "must be one
    of CHECKING, SAVINGS"}`. The rejected value is not echoed (decided
    2026-12-14, option b).
- **400 without `errors[]`.** The JSON is malformed.
- **422 `unsupported-currency`.** `currency` is well-formed but not in
  `currencies`, or is in it with `active = false`. No row is written.
- **409 `duplicate-account`.** The user already has a non-CLOSED account with
  the same `type` and `currency`. No row is written.
- **CLOSED does not block.** A CLOSED account with the same `type` and
  `currency` does not prevent creation.
- **401.** The token is missing, invalid or expired, or the token's user no
  longer exists.
- **403.** The user exists but is not ACTIVE. Nothing is persisted.

### GET /api/v1/accounts

- **200.** Returns a plain JSON array of the caller's accounts, all statuses
  included. Ordered by `createdAt` ascending, then `id`. Returns `[]` when the
  caller has none.
- Another user's accounts never appear.
- 401 and 403 as for POST.

### GET /api/v1/accounts/{id}

- **200.** The account is the caller's. Same body shape as POST.
- **404.** The account does not exist **or belongs to another user**. Both
  cases return an identical body, so the response does not reveal whether an
  id exists.
- **400.** `{id}` is not a UUID.
- 401 and 403 as for POST.

## 4. Error table

| Status | When | `type` | `title` |
|---|---|---|---|
| 400 | Invalid field, currency format or enum value (with `errors[]`); malformed JSON, non-UUID id | `about:blank` | Validation failed / Bad Request |
| 401 | Missing, invalid or expired token; user deleted after login | `about:blank` | Unauthorized / Invalid credentials |
| 403 | User exists but is not ACTIVE | `about:blank` | User not active |
| 404 | Account missing or not owned by the caller | `about:blank` | Account not found |
| 409 | Open account with the same (user, currency, type) | `tag:engalaa12.github.io,2026:problems/duplicate-account` | Account already exists |
| 422 | Currency unknown or inactive | `tag:engalaa12.github.io,2026:problems/unsupported-currency` | Unsupported currency |

The full catalogue of typed problems is in
[`docs/api/problem-types.md`](../api/problem-types.md). `AccountControllerTest`
proves the unknown-enum 400 and the non-UUID id 400. The non-UUID case uses
`ResponseEntityExceptionHandler`'s `TypeMismatchException` handling.

## 5. Failure and concurrency scenarios

| Scenario | Expected behavior | Guarded by |
|---|---|---|
| Double-click or client retry on POST | One account; the retry gets 409, never 500 | Partial unique index + violation translation |
| N concurrent identical POSTs | Exactly one 201, N−1 409, one row | Same; concurrency test modelled on `AuthControllerTest` (registration race) |
| Concurrent POSTs with different type or currency | All succeed | Index key includes type and currency |
| Currency deactivated between the lookup and the insert | Account is created. Accepted: the FK guards existence only, and deactivation is a data migration | ADR-0004 |
| User disabled between the status check and the commit | That one request completes. Accepted: no API disables users today | ADR-0005 |
| Any other integrity violation (e.g. NOT NULL) | Propagates as 500, never disguised as 409 | Unit test, as in `RegisterServiceTest` |
| Probing another user's account id | 404, indistinguishable from a missing id | Owner-scoped query |
| Deleting a user who owns accounts | Rejected by the database | FK `ON DELETE RESTRICT` (ADR-0004) |
| User deleted between the status check and the insert | `fk_accounts_user` violation propagates as 500. Accepted: no API deletes users, and the deletion itself would be blocked once the user owns an account | `AccountServiceTest` (other violations propagate) |

## 6. PR plan

Each PR is a branch off `dev` in the milestone "Stage 2 - Accounts". Every
code PR shows the code-reviewer agent's findings before it is proposed.
`TODO(human)` marks logic Alaa writes and the agent reviews.

### PR0 · #17 Reject inactive users · `fix/17-reject-inactive-users`

- **Change:**
  - add a shared `requireActive(userId)` check in the user service layer;
  - add `UserNotActiveException` → 403;
  - make `/me` use the check.
- **Tests first:**
  - integration: `/me` returns 403 for a user set to DISABLED via SQL;
  - integration: a deleted user still gets 401;
  - unit: missing user, DISABLED user, ACTIVE user.
- **TODO(human):** the body of `requireActive`.
- **Definition of Done:**
  - `./mvnw -B verify` passes;
  - the README API table is updated;
  - ADR-0005 is Accepted;
  - #17 AC 1–3 and 5 are done (AC 4 stays for Stage 3);
  - a learning note is added.

### PR1 · Schema · `feature/stage2-accounts-schema`

- **Change:**
  - migration `V2`: `currencies`, seeded with AED and USD;
  - migration `V3`: `accounts`, with CHECKs, FKs, `version`, the partial
    unique index and an index on `(user_id, created_at)`;
  - entities, enums and repositories.
- **Tests first** (Testcontainers):
  - the seed data is present;
  - the FK and CHECK constraints reject bad rows;
  - the partial index allows and rejects the right combinations;
  - a two-transaction concurrency test: exactly one insert commits;
  - deleting a user who owns an account is rejected;
  - the context starts under `ddl-auto: validate`.
- **TODO(human):** the partial index DDL; the concurrency test's assertions.
- **Definition of Done:**
  - migrations apply on a clean database and on an existing V1 database;
  - ADR-0004 is Accepted;
  - a learning note is added.

### PR2 · B1 create · `feature/stage2-create-account`

- **Change:**
  - `POST /api/v1/accounts`;
  - the request and response DTOs;
  - `AccountService.create`: active check, then currency check, then insert
    with violation translation;
  - the 409 and 422 problem types.
- **Tests first:**
  - every POST criterion above;
  - 8 concurrent identical POSTs → 1×201 and 7×409, one row;
  - unit: only the named index maps to 409.
- **TODO(human):** `AccountService.create`; `isDuplicateAccountViolation`.
- **Definition of Done:**
  - CI passes;
  - README, `.http` and Postman requests are updated;
  - a learning note is added.

### PR3 · B2 read · `feature/stage2-read-accounts`

- **Change:**
  - `GET /api/v1/accounts`;
  - `GET /api/v1/accounts/{id}`;
  - an owner-scoped repository query;
  - 404 for missing or not-owned accounts.
- **Tests first:**
  - every GET criterion above, including 404 for another user's account and
    400 for a non-UUID id.
- **TODO(human):** the owner-scoped lookup.
- **Definition of Done:**
  - CI passes;
  - README Stage 2 is marked Done;
  - the project-context baseline and handover are updated;
  - a learning note is added.

## 7. How to verify (once implemented)

```bash
# Log in and keep the token
T=$(curl -s -X POST localhost:8081/api/v1/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"qa@example.com","password":"s3cret-password"}' | jq -r .accessToken)

# Create: expect 201 and a Location header
curl -i -X POST localhost:8081/api/v1/accounts -H "Authorization: Bearer $T" \
  -H 'Content-Type: application/json' -d '{"type":"CHECKING","currency":"AED"}'

# Same request again: expect 409, tag:...duplicate-account
# {"type":"CHECKING","currency":"EUR"}: expect 422, tag:...unsupported-currency
# {"type":"CHECKING","currency":"aed"}: expect 400 with errors[0].field = "currency"

# List and get one: expect 200
curl -i localhost:8081/api/v1/accounts -H "Authorization: Bearer $T"
curl -i localhost:8081/api/v1/accounts/<id> -H "Authorization: Bearer $T"
```
