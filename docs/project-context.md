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

Source: `C:/Users/ElienAlaa/Downloads/P0 Banking Core — Project Brief & Kickoff Pack.docx`.
The source file is external to the repository and may be unavailable elsewhere.

- Proposed ownership (still subject to architecture discussion): account-service
  owns users/account lifecycle; transaction-service owns ledger, balances,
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

Source inspection only; tests and application startup were not run for this review.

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
- Accounts, ledger, idempotency, outbox, notification delivery and gateway routing
  are not implemented. Other services are scaffolds.
- Compose starts Postgres 17, Kafka 3.9.1 KRaft and Mailpit only; there are no
  application build definitions in the current Compose file. Redis is not present.
- Postgres host port is **54322**, container port 5432. Initialization creates
  separate databases and owner roles for the three services.
- No existing ADR directory or GitHub Actions workflow was found in this review.

## Questions to revisit before the relevant increment

- Resolve proposed service boundaries, account validation and concurrent status
  changes before ledger implementation.
- Decide gateway/service token validation and identity trust boundary.
- Decide money representation, ledger locking and balance-read consistency.
- Decide polling outbox versus CDC; database topology; event contracts;
  idempotency scope/request hash/replay behavior; integration versus E2E tests.
- Align the brief's response envelope with current direct DTO/error responses.
- README's database port is stale (5432 versus Compose 54322).
- Registration's existence check does not handle a concurrent unique-index
  violation as a domain conflict; review this behavior with a concurrency test.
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

Current stage: Stage 1 built; user will resume Stage 2 later. No next-stage
implementation is authorized by this context note. Start future sessions by
reading this file, the README and relevant code; record accepted decisions as
ADRs and update the observed baseline after completed increments.

Latest completed work (2026-11-08): reviewed the kickoff brief and Stage 1 source,
created this context record, and added root `AGENTS.md` with the agreed workflow.
Then confirmed retaining the current Spring versions and expanded the instructions
for code quality, structure, tests, documentation and architectural judgment.
This was documentation-only work; no application tests were run. Next suggested
session: discuss Stage 2 accounts scope and its acceptance criteria. That
implementation has not yet been requested.
