# Baseline audit and Stage 2 open questions

**Date:** 2026-12-03 · **Branch:** `dev` at `7b613b4` · **Type:** read-only review

Checks the "Observed implementation baseline" in
`docs/context/project-context.md` (recorded 2026-11-08) against the code,
lists changes since then and collects open questions for Stage 2 (accounts).

**Method:** source inspection only. Tests and application startup were **not**
run. VERIFIED means confirmed in source at the cited location; ASSUMPTION means
inferred, not confirmed.

**Summary:** no application code has changed since 2026-11-08. The recorded
baseline still holds, with a few details missing or understated (see 1.2).
The only changes are in the docs layout, and they are not committed yet.

## 1. Baseline check

### 1.1 Recorded claims

| Baseline claim | Result | Evidence |
|---|---|---|
| Maven multi-module, Java 21, Boot 4.1.2, Cloud 2025.1.4 | VERIFIED | `pom.xml:8`, `pom.xml:19-20`, modules at `pom.xml:23-28` |
| Register, login, JWT, `/auth/me`, JWKS, health | VERIFIED | `AuthController.java:32-48`, `JwksController.java:23`, `SecurityConfig.java:34-36`, `application.yml:35` |
| Email normalized, BCrypt, JPA, Flyway unique index on `lower(email)` | VERIFIED | `RegisterService.java:24,28,33-35`, `SecurityConfig.java:22`, `V1__create_users_table.sql:11` |
| RSA keys: configured PEM files or a throwaway key generated at startup | VERIFIED | `JwtKeyConfig.java:52-59` |
| account-service checks its own tokens; the gateway doesn't check any yet | VERIFIED | `JwtKeyConfig.java:74-76`; `api-gateway/src` contains only the Application class |
| Tests cover register, duplicate/invalid, login, protected access, JWKS | VERIFIED | `AuthControllerTest.java:29-139` (10 tests) |
| Testcontainers starts Postgres and Kafka | VERIFIED | `TestcontainersConfiguration.java:15,21` |
| Accounts, ledger, idempotency, outbox, notifications and gateway routing not built; other services are scaffolds | VERIFIED | Each of the other three modules has only an Application class and a context test. Their POMs already declare dependencies (Redis, Kafka, Resilience4j) that no code uses. |
| Compose has Postgres 17, Kafka 3.9.1 KRaft and Mailpit; no app services; no Redis | VERIFIED | `docker-compose.yml:5,22,28,39` |
| Postgres host port 54322; one database and owner role per service | VERIFIED | `docker-compose.yml:11`, `docker/postgres-init/01-init-databases.sql:6-13` |
| No ADRs, no GitHub Actions | VERIFIED | `docs/adr/` and `.github/` don't exist |
| README port is out of date (5432 vs 54322) | VERIFIED, and wider than recorded | Also wrong in `account-service/src/main/resources/application.yml:9` and `account-service/.env.example:6`, plus `README.md:78,195,229`. A fresh setup points at the wrong port unless the local `.env` overrides it. `.env` was not opened. |
| Registration race gives a raw error instead of a 409 | VERIFIED | `RegisterService.java:25-29` checks, then inserts. A concurrent duplicate hits the unique index and falls through to the catch-all handler (`GlobalExceptionHandler.java:40`), which returns 500. |
| Token issuer isn't checked; key ID changes on every restart | VERIFIED | `JwtKeyConfig.java:76` uses no issuer validator. `JwtKeyConfig.java:85` gives a random key ID even when key files are configured. |
| Passwords over 72 bytes can break BCrypt | ASSUMPTION | `RegisterRequest.java:14` caps at 72 *characters*, and non-ASCII characters take several bytes each. Whether the encoder then throws (giving a 500) or silently cuts the password short depends on the Spring Security version. Not checked. |

Source paths above are relative to
`account-service/src/main/java/com/alaa/banking/accountservice/` (main) or
`account-service/src/test/java/com/alaa/banking/accountservice/` (tests),
unless a full path is given.

### 1.2 Not mentioned in the baseline

- **Role is hard-coded.** Every token gets `scope = "USER"`
  (`TokenService.java:30`). There's no role field on the user, so requirement
  A3 (USER/ADMIN roles) is not started.
- **Controller talks to the database directly.** `/me` calls the repository
  itself (`AuthController.java:46`), which breaks the AGENTS.md rule to keep
  that logic out of controllers.
- **Kafka is required but unused.** account-service declares Kafka
  (`account-service/pom.xml:26`) and its tests start a Kafka container, but no
  code uses Kafka.
- **Test names don't follow the convention.** The brief asks for
  `should…When…` names; e.g. `AuthControllerTest.java:29` doesn't use them.

## 2. Changes since 2026-11-08

- **No new commits.** The latest is `7b613b4` on 2026-11-08, and `dev` is
  7 commits ahead of `main`.
- **Uncommitted changes (as of 2026-12-03):**
  - `docs/project-context.md` has been moved to
    `docs/context/project-context.md`. The move is staged but not committed.
    `AGENTS.md:22` and `AGENTS.md:103` still point to the old path.
  - New, untracked: `docs/context/p0-brief.md` (Markdown copy of the brief)
    and `docs/context/project_guide_v1.md`. The context file still points to
    an external Windows `.docx` (`docs/context/project-context.md:40`).
    `project_guide_v1.md` is presumably the "original project guide" that the
    brief's §9 refers to for the response envelope.
  - Untracked `.DS_Store` files, which `.gitignore` doesn't cover.

## 3. Open questions for Stage 2 (accounts)

These are questions to settle before implementation, not decisions.

### Scope

1. **What's in Stage 2?** B1 (create) and B2 (list/get) only touch
   account-service. B3 (balance) depends on a ledger that doesn't exist yet,
   and B4 (close only at zero balance) needs that balance. *Recommendation:*
   B1 and B2 now, with B3 and B4 moving to after Stage 3.
2. **Week 1 gaps first?** CI and ADR-001 (service boundaries) were week-1
   deliverables and are missing. *Recommendation:* a minimal CI workflow and
   ADR-001 before Stage 2, so new endpoints land with an automated test check.

### Domain model

3. **Currency:** is it set per account and fixed after creation? Which
   currencies are allowed — a short list, or a single currency in P0?
4. **Account identifier:** UUID only, or also a readable account number?
5. **System/cash accounts** (needed by C1 deposits and withdrawals): should
   they live in account-service as type `SYSTEM` (as the brief's model
   suggests), or inside transaction-service as ledger-only accounts? This
   shapes ADR-002.
6. **Limits:** how many accounts per user, per type, or per currency?

### Ownership, security and consistency

7. **Other users' accounts:** return 404 (hides that the account exists) or
   403? *Recommendation:* 404.
8. **Roles:** are USER/ADMIN (A3) part of Stage 2? Who can freeze or unfreeze
   an account (B5)? Today every token says USER.
9. **Duplicate creates:** does `POST /accounts` need an `Idempotency-Key`?
   C3 says every command should have one, and without it a client retry
   creates a second account.
10. **Status changes:** what's allowed (e.g. ACTIVE ↔ FROZEN, CLOSED is
    final)? Use optimistic locking (`@Version`) for concurrent changes? How do
    we prevent a close and a posting that is still in progress from both
    succeeding?
11. **How transaction-service learns that an account exists, who owns it and
    its status:** a direct call with a circuit breaker, or a local copy kept up
    to date by `account.created` events? The second means an outbox in
    account-service as well. Decide now even if it's built later, because it
    determines whether Stage 2 publishes events.
12. **Disabled users:** should creating an account require an ACTIVE user? A
    disabled user's token stays valid for up to 15 minutes.

### API contract and code structure

13. **Response format:** adopt the brief's `success/data/error` wrapper or
    keep the current DTOs plus `ApiErrorResponse`? Decide before adding
    endpoints, because changing it later breaks existing clients.
14. **Balance URL:** the brief puts `/accounts/{id}/balance` under accounts,
    but the data belongs to transaction-service. Should the gateway route that
    path to transaction-service, or should the URL change?
15. **Code layout:** add an `account` package alongside `auth` and `user`,
    with a service layer between controllers and repositories (and fix `/me`
    the same way)?

### Housekeeping (needs approval)

16. Fix port 5432 → 54322 in the places listed in 1.1.
17. Update the context-file path in `AGENTS.md` and the context file's pointer
    to the brief.
18. Decide whether to commit `p0-brief.md` and `project_guide_v1.md`.
19. Add `.DS_Store` to `.gitignore`.
20. Fix the registration race so it returns 409, with a concurrency test.

**Priority:** questions 1, 5, 11 and 13 matter most: they decide Stage 2's
scope and contract and lock in choices for Stage 3.
