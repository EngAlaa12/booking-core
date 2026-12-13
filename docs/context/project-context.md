# Project context and collaboration agreement

Recorded on 2026-11-08. This file preserves project context across sessions;
verify implementation status against the code before starting new work.

Standing collaboration instructions live in the root `AGENTS.md`. This file
tracks project state and handover rather than replacing those instructions.

## Owner and learning goals

- Alaa has 6+ years of backend experience and wants to refresh Java, Spring,
  microservices and interview skills through hands-on implementation.
- Act as a senior solution architect / staff engineer: challenge assumptions,
  explain trade-offs and distinguish recommendations from accepted decisions.
- Treat cloud/platform engineering and AI as beginner learning areas. Introduce
  concepts and tools gradually, using this project for practical exercises.
- Work one stage and one small increment at a time. Discuss architecture before
  implementing it; do not implement later stages without an explicit request.
- For each increment: explain the problem and alternatives, agree on the design,
  implement the requested slice, verify meaningful behavior, and explain relevant
  Java/Spring concepts and interview questions.
- Keep explanations concise and concrete. Push back on scope creep. Provide
  official references when explaining version-sensitive technical behavior.

## Roadmap

- P0 Banking Core (~6 weeks): Java 21, Spring, Postgres, Flyway, Kafka KRaft,
  Redis, Docker Compose, Testcontainers and GitHub Actions. Three services plus
  a gateway. Identity, accounts, balanced ledger postings, idempotency, outbox
  and event-driven notifications.
- P1 Ledger + Platform (~10 weeks): harden the existing ledger and introduce
  Terraform, AWS EKS/RDS/ECR/Secrets Manager, Helm, ArgoCD, observability and k6.
- P2 AI Compliance Copilot (~10 weeks): Spring AI or LangChain4j, pgvector,
  one LLM API, RAG, structured outputs, evaluations and guardrails.
- P0 should evolve into P1/P2. Do not build their infrastructure prematurely.
- Initial budget from the brief: 8-10 hours/week; estimates may be re-baselined.

## Brief and domain constraints

Source: [`docs/context/p0-brief.md`](p0-brief.md) (Markdown copy of the
kickoff brief, committed to the repository).

- Ownership (accepted in ADR-0001): account-service owns users/account
  lifecycle; transaction-service owns ledger, balances, system/cash accounts,
  idempotency and outbox; notification-service owns delivery/deduplication.
- Balanced, append-only debit/credit entries from P0; balance derived from ledger.
- No floating-point money; one currency per transaction in P0.
- Prefer one local ACID transaction for a transfer; distributed coordination
  requires an actual cross-service need and explicit design discussion.
- Outbox write and posting share a transaction; publication is at least once,
  with idempotent consumers. These are requirements, not implemented behavior.
- Concurrency tests must establish no double-spend or lost postings.
- No unmeasured performance claims; k6 baseline belongs to P1.
- Public deliverables include README, architecture diagram, ADRs, tests and CI.
- Must requirements take priority; cut Should/Could scope before expanding time.

## Observed implementation baseline

Source re-inspected 2026-12-11 (no build run that day). The last local
`./mvnw -B verify` ran on 2026-12-06 with all modules green; tests have been
added since. Recheck before relying on it.

- Maven multi-module repository, Java 21; parent currently Spring Boot **4.1.2**
  with Spring Cloud **2025.1.4**, despite the original brief specifying Boot 3.
- Stage 1 identity is implemented in account-service: register, login, JWT,
  authenticated `/api/v1/auth/me`, public JWKS and health endpoint.
- Registration normalizes email, hashes passwords with BCrypt, persists via JPA
  and uses a Flyway migration with a unique index on `lower(email)`.
- JWTs use RSA keys (configured PEM resources or ephemeral local keys).
  account-service currently validates its own tokens; gateway auth is future work.
- Integration test source covers registration, duplicate/invalid requests,
  login, protected access and JWKS; Testcontainers provisions Postgres and Kafka.
- `users.status` is ACTIVE or DISABLED; no API changes it. Login rejects
  non-ACTIVE users with the generic 401. Authenticated endpoints re-check the
  caller through `ActiveUserService.requireActive`: missing user → 401,
  non-ACTIVE → 403 "User not active" (#17, ADR-0005: `/me` and every
  `/api/v1/accounts` endpoint).
- Stage 2 accounts (branch `feature/stage2-accounts`, 2026-12-14; recheck
  after merge):
  - account-service owns `currencies` (V2) and `accounts` (V3).
  - Endpoints: `POST /api/v1/accounts`, `GET /api/v1/accounts`,
    `GET /api/v1/accounts/{id}`.
  - At most one non-CLOSED account per (user, currency, type), enforced by a
    partial unique index.
  - No balance, close or freeze yet, and no endpoint changes an account's
    status.
- Ledger, idempotency, outbox, notification delivery and gateway routing are
  not implemented. Other services are scaffolds.
- Compose starts Postgres 17, Kafka 3.9.1 KRaft and Mailpit only; there are no
  application build definitions in the current Compose file. Redis is not present.
- Postgres host port is **54322**, container port 5432. Initialization creates
  separate databases and owner roles for the three services.
- ADRs live in `docs/adr/` (added 2026-12-03). GitHub Actions CI
  (`.github/workflows/ci.yml`, added 2026-12-06) runs `./mvnw -B verify`.
- Tests ignore the local `.env`: a test-only `application.properties` blanks the
  JWT key locations so tests always use an ephemeral key.

## Questions to revisit before the relevant increment

- Design concurrent status changes (close/freeze) against in-flight postings
  before ledger implementation (see ADR-0002 consequences).
- Decide gateway/service token validation and identity trust boundary.
- Decide money representation, ledger locking and balance-read consistency.
- Decide polling outbox versus CDC; event contracts; idempotency scope/request
  hash/replay behavior; integration versus E2E tests.
- Decide routing for `GET /accounts/{id}/balance` (data owned by
  transaction-service) before B3.
- Decide how transaction-service learns currency minor units (its own copy of
  the reference data or the ADR-0002 call) before Stage 3 postings.
- Resolved 2026-12-11: the allowed currency list is a reference table
  (ADR-0004).
- Review issuer validation, key ID stability across restarts, invalid/expired
  token coverage and UTF-8 password byte limits when revisiting identity.

## Accepted decisions

- 2026-11-08: retain the current Spring stack (Spring Boot 4.1.2 and Spring
  Cloud 2025.1.4), with Java 21. This supersedes the brief's Boot 3 target.
  Framework version changes require an explicit discussion and agreed reason.
- Engineering expectations are explicit in `AGENTS.md`: clean readable code,
  consistent feature/responsibility structure, pragmatic design patterns,
  meaningful tests, current documentation and staff-level architectural review.
  Apply these throughout each agreed increment without implementing future scope.
- 2026-12-03: [ADR-0001](../adr/0001-service-boundaries.md): three services
  plus a gateway in one Maven repository, one database per service;
  system/cash accounts are ledger-only accounts in transaction-service.
- 2026-12-03: [ADR-0002](../adr/0002-account-validation.md): in P0,
  transaction-service validates accounts by calling account-service
  synchronously through a Resilience4j circuit breaker and fails closed;
  an event-fed projection follows in P1.
- 2026-12-03: [ADR-0003](../adr/0003-api-errors.md): plain DTOs on success;
  errors as RFC 9457 `ProblemDetail`; no `success`/`data` wrapper.
- 2026-12-03: Stage 2 scope is B1 (create account) and B2 (list own accounts,
  get account details) only, with these defaults:
  - One fixed currency per account, set at creation (allowed list: the
    `currencies` reference table, [ADR-0004](../adr/0004-account-model.md)).
  - UUID identifiers.
  - Another user's account returns 404.
  - No roles yet (A3 deferred).
  - Optimistic locking with `@Version` on the account.
  - CLOSED is a final status.
  - Creating an account requires an ACTIVE user.

  Deferred: idempotency (including on `POST /accounts`) to Stage 3; B3
  (balance) and B4 (close) until after the ledger exists.
- 2026-12-11 (architecture session): Stage 2 account model and API.
  [ADR-0004](../adr/0004-account-model.md) and
  [ADR-0005](../adr/0005-user-status-recheck.md) stay Proposed until the docs
  PR merges. Details are in
  [`docs/features/stage2-accounts.md`](../features/stage2-accounts.md).
  - **Currencies:** reference table `currencies(code CHAR(3) PK, minor_units,
    active)`, seeded with AED and USD (2 minor units). `accounts.currency` is
    an FK. Adding a currency is a data migration only.
  - **Type and status:** type `CHECKING | SAVINGS`; `SYSTEM` stays in
    transaction-service (ADR-0001). Status `ACTIVE | FROZEN | CLOSED`; no
    freeze endpoint in Stage 2.
  - **Uniqueness:** at most one non-CLOSED account per (user, currency, type),
    enforced by a partial unique index. A violation, including the concurrent
    case, returns 409.
  - **API:**
    - `POST /api/v1/accounts` returns 201 with a `Location` header;
    - `GET /api/v1/accounts` returns a plain array ordered by `createdAt`;
    - `GET /api/v1/accounts/{id}` returns one account;
    - responses carry `id`, `type`, `currency`, `status`, `createdAt`.
  - **Errors:**
    - 400 for an invalid body or UUID, including a currency not matching
      `^[A-Z]{3}$`;
    - 401;
    - 403 for a user that is not ACTIVE;
    - 404 for a missing or not-owned account;
    - 409 for a duplicate;
    - 422 for an unknown or inactive currency.
  - **Problem types:** 409 and 422 use stable `tag:` URIs
    (`tag:engalaa12.github.io,2026:problems/...`).
  - **User status (#17, ADR-0005):** account-service re-checks the caller on
    every authenticated endpoint. A missing user gets 401; a non-ACTIVE user
    gets 403.

## Agreed workflow

1. Pick one small behavior and define scope and acceptance criteria.
2. Discuss concepts, design alternatives, trade-offs and failure cases.
3. Agree on consequential architecture choices before coding. Existing approval
   remains valid; routine details within the agreed slice do not need reapproval.
4. Implement only the requested slice, then verify meaningful behavior with
   appropriate checks. Report what actually ran and any remaining limitations.
5. Review relevant Java/Spring concepts and a few interview questions when useful.
6. Update affected docs and this handover; record accepted architecture decisions
   in `docs/adr/`. Move to the next increment when the user requests it.

Discussion-only sessions do not authorize application code changes. Introduce
cloud and AI concepts from beginner foundations when their phases arrive.
Use official references for version-sensitive explanations and keep learning
notes proportional to the task.

At the end of an implementation session, capture: completed behavior, accepted
decisions, checks/results, remaining issues and the next suggested increment.
Keep suggested work clearly separate from approved work.

## Session handover

**Current stage: Stage 2 complete, in review (2026-12-14).** Branch
`feature/stage2-accounts`, one PR into `dev`. Stage 3 is not authorized.

**Workflow change (2026-12-14):** lean workflow recorded in AGENTS.md. One
branch and PR per stage slice. Only API contracts, schema, ADRs, status codes,
security and plan deviations need Alaa's approval. For Stage 2, Alaa asked the
agent to write the TODO(human) parts. They are marked `LEARN(stage2)` and
listed under "To study" in `docs/learning/stage-2-accounts.md`.

**Stage 2, branch `feature/stage2-accounts` (2026-12-14), three commits:**
1. **Schema (#19).**
   - V2 creates `currencies`, seeded with AED and USD.
   - V3 creates `accounts` with CHECKs, FKs (`ON DELETE RESTRICT`), `version`,
     the partial unique index `uq_accounts_owner_currency_type_open`
     (`WHERE status <> 'CLOSED'`) and `ix_accounts_user_created`.
   - ADR-0004 Accepted.
   - `AccountSchemaTest`; `MigrationUpgradeTest` (upgrade from V1).
2. **B1 create (#20).**
   - `POST /api/v1/accounts`: 201 with a `Location` header.
   - 409 `duplicate-account` and 422 `unsupported-currency`, both with
     `tag:` problem types (ADR-0004 decision 5, `docs/api/problem-types.md`).
   - An unknown enum value returns `errors[]` (option b).
   - A user disabled after login gets 403 and nothing is persisted (#17 AC 3).
   - The concurrency test sends 8 identical creates: one 201, seven 409.
   - `.http` and Postman requests added.
3. **B2 read (#21).**
   - `GET /api/v1/accounts`: all statuses, oldest first.
   - `GET /api/v1/accounts/{id}`: an account owned by someone else gets the
     same 404 as an unknown id; a non-UUID id gets 400.
- **Code review (2026-12-14):** no blockers. A fourth commit fixes:
  - a contract bug found while checking a review nit: `"type": 0` or `1`
    created an account, because Jackson read the number as the enum's
    position. Fixed with `fail-on-numbers-for-enums` in `application.yml`;
  - a non-UUID id echoed the raw value in `detail`;
  - the schema race test now proves the lock wait through
    `pg_stat_activity`;
  - small test and spec gaps.
  Not changed: the reviewer suggested moving the AGENTS.md workflow change out
  of this PR, but Alaa asked for it to be recorded here.
- **Checks:** `./mvnw -B -pl account-service verify` passed 78/78 on
  2026-12-14. Each commit was green when made (39, 64, 72, 78).
- **Base:** branched from the #22 tip because #22 was not merged yet. The
  PR diff includes #22's commits until #22 is merged into `dev`.

**PR0 (#17), PR #22, branch `fix/17-reject-inactive-users` (2026-12-13):**
- `ActiveUserService.requireActive` (written by Alaa): a missing user gets
  401, a non-ACTIVE user gets 403. `/me` uses it. ADR-0005 Accepted.
- AC 4 moved to #23 (milestone Stage 3 - Ledger). The login timing leak is
  #24 (milestone Stage 1 - Hardening).

Start future sessions by reading this file, the README and relevant code.
Record accepted decisions as ADRs and update the observed baseline after
completed increments.

**Plan session (2026-12-11), docs only, merged as PR #18 on 2026-12-12:**
- Recorded the architecture-session decisions:
  - [ADR-0004](../adr/0004-account-model.md) (account model), Proposed;
  - [ADR-0005](../adr/0005-user-status-recheck.md) (user status re-check,
    #17), Proposed.
- Wrote the feature spec with acceptance criteria, the error table, failure
  and concurrency scenarios, and the PR plan:
  [`docs/features/stage2-accounts.md`](../features/stage2-accounts.md).
- Added a status note to the brief. Its body is unchanged.
- No application tests were run (docs only).

**Original PR plan** (milestone "Stage 2 - Accounts", created 2026-12-12). It
was superseded on 2026-12-14 by one branch with one commit per step:
- PR0: #17, ACTIVE-user check;
- PR1: #19, schema;
- PR2: #20, B1 create;
- PR3: #21, B2 read.
The `(user_id, created_at)` index was kept (decided 2026-12-14), and the enum
`errors[]` question was decided as option b.

**Open items found while re-verifying:**
- Issue #9 is still open although PR #16 delivered it. Close it.
- README stage numbering lists Idempotency as Stage 4 (`README.md`, Project
  status), but this file defers idempotency to Stage 3. Reconcile when the
  README is next edited.
- Resolved 2026-12-14: ADR-0004's FK and `@Version` details were accepted
  with the schema.

**Next gate:**
1. Alaa merges #22, then reviews and merges the Stage 2 PR.
2. Close #19, #20 and #21 on merge. #17 stays open until #22 is merged; AC 4
   continues in #23.
3. Stage 3 (ledger) is not authorized. Start it explain-first.

Stage 1 history follows.

Latest completed work (2026-12-03):
- Audited the baseline (`docs/audit/2026-12-03-baseline-audit.md`).
- Fixed the Postgres port and doc paths.
- Added AGENTS.md rules.
- Recorded ADRs 0001–0003 and the Stage 2 scope.

All of this was documentation and config only; no application tests were run.

Then (2026-12-06):
- Committed the Postman collection (`requests/`).
- Added the AGENTS.md learning protocol and `docs/learning/stage-1-identity.md`.
- Isolated account-service tests from the local `.env`.
- Added the CI workflow.

Local `./mvnw -B verify` passed: 14/14 tests across 4 modules. The first CI
run happens on the next push.

Then: errors migrated to RFC 9457 ProblemDetail (PR #3, merged into `dev`).
This also fixed malformed JSON returning 500 and invalid tokens returning an
empty 401.

Workflow from here: each change goes on its own branch (`feature/*`, `fix/*`)
off `dev`. Alaa reviews and merges.

Then: registration race fixed on branch `fix/registration-race` (merged into
`dev` as PR #4). A concurrency test proved 7 of 8 simultaneous duplicate
sign-ups returned 500. They now return 409, by translating the
`uq_users_email` violation.

Follow-ups are tracked as GitHub issues in the milestone "Stage 1 - Hardening";
check GitHub for their current state. #9 (/me via the service layer) is
delivered by PR #16, including an integration test for "valid token, deleted
user → 401". #17 (re-check user status on authenticated writes) came from that
review and should be settled before Stage 2 write endpoints.

All approved 2026-12-03 steps are done. PR #16 (/me via the service layer) is
merged into `dev`. The Stage 2 increment definition is now in progress (see
above).

Earlier (2026-11-08): reviewed the brief and Stage 1 source, created this
record and `AGENTS.md`, and confirmed the Spring versions.
