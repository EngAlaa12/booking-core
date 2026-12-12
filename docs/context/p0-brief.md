# P0 Banking Core — Project Brief & Kickoff Pack

> **Status (2026-12-11):** this is the 28 Oct 2026 kickoff snapshot, kept for
> history. Where it differs from later decisions, those decisions apply:
> - Spring Boot 3 → Spring Boot 4.1.2 and Spring Cloud 2025.1.4
>   ([project context](project-context.md#accepted-decisions));
> - the §9 response envelope → RFC 9457 problem details
>   ([ADR-0003](../adr/0003-api-errors.md));
> - the `SYSTEM` account type → ledger-only accounts in transaction-service
>   ([ADR-0001](../adr/0001-service-boundaries.md)).
>
> The current plan and decisions are in [project-context.md](project-context.md).

**Owner:** Alaa Al-Shaikh · **Date:** 28 Oct 2026 · **Status:**
Pre-architecture (requirements and plan agreed, architecture to be
discussed)

## 1. Purpose and context

P0 is the first of three sequenced portfolio projects. It is a **Banking
Core** built with Java and Spring microservices, designed as a stepping
stone rather than a throwaway.

| Phase                            | Goal                                                                         | Target skills                                                                       |
|----------------------------------|------------------------------------------------------------------------------|-------------------------------------------------------------------------------------|
| **P0 Banking Core** (this brief) | Refresh Java, Spring and microservices; ship a clean, tested, CI-backed repo | Spring Boot 3, Kafka, Postgres, Outbox, idempotency, Testcontainers, GitHub Actions |
| **P1 Ledger + Platform**         | Harden P0 into a double-entry ledger and deploy it on a real platform        | Terraform, AWS (EKS), ArgoCD, Prometheus/Grafana, SLOs, k6                          |
| **P2 AI Compliance Copilot**     | AML/KYB alert triage with RAG, evals and guardrails; FDE-style discovery     | Spring AI or LangChain4j, pgvector, evals                                           |

**Career target:** Platform Engineer and/or FDE roles at fintechs such
as Revolut and large enterprises. P3 (a startup built on P2) comes
later.

**Design principle:** every P0 decision should make P1 an *evolution* of
P0, not a rewrite.

## 2. Constraints and learning goals

- **Background:** 6+ years of backend experience (Java, Spring Boot,
  Kafka, Redis, PostgreSQL, MongoDB, Docker; fintech and travel
  domains).

- **No hands-on experience yet:** Terraform, EKS, ArgoCD,
  Prometheus/Grafana SLOs, k6, Kotlin, Flyway, gRPC, GraphQL.

- **Time budget:** about 8–10 hours a week, around 6 weeks for P0
  (estimate, to be re-baselined).

- **Goal for P0:** refresh core skills while studying the platform tools
  in parallel. Each new tool arrives later as a small PR with a README
  note.

- **Public deliverable:** a GitHub repo with README, architecture
  diagram, ADRs, tests and CI.

- **Rule:** no unmeasured performance claims in the README. Numbers are
  added only after a k6 baseline in P1.

## 3. Scope

**In scope (P0):**

- Three services plus an API gateway: account-service,
  transaction-service, notification-service, api-gateway.

- JWT authentication, accounts, deposits, withdrawals, transfers and
  history.

- Ledger-style, balanced debit/credit entries from day one.

- Event-driven notifications via Kafka and the Transactional Outbox
  pattern.

- Idempotency, optimistic locking where relevant, and a basic circuit
  breaker.

- Docker Compose environment, Flyway migrations, Testcontainers tests,
  GitHub Actions CI.

**Out of scope (deferred):**

- Eureka and Zookeeper (Kubernetes provides discovery in P1; Kafka runs
  in KRaft mode).

- Kubernetes, Terraform, ArgoCD, SLO dashboards (P1).

- Fraud scoring, RAG search, AI agents (P2).

- gRPC and GraphQL (optional one-week side increments later).

- Kotlin (optional later; P0 stays on Java 21).

- Real payments, regulatory compliance, PCI-DSS. This is a showcase
  system, not a licensed bank.

## 4. Personas

1.  **Customer (end user):** registers, opens accounts, moves money,
    sees history.

2.  **Developer / consumer service:** calls the APIs and expects safe
    retries and clear errors.

3.  **Operator (you, later SRE):** needs health checks, logs,
    correlation IDs and reproducible local environments.

## 5. Functional requirements

Priority uses MoSCoW (M = must, S = should, C = could).

### Epic A: Identity and access

| ID  | Requirement                                                               | Priority |
|-----|---------------------------------------------------------------------------|----------|
| A1  | A user can register and log in; the system issues a signed JWT            | M        |
| A2  | The gateway validates JWTs; services trust only gateway-verified identity | M        |
| A3  | Role model with USER and ADMIN                                            | S        |
| A4  | Login event triggers a notification                                       | C        |

### Epic B: Accounts

| ID  | Requirement                                                     | Priority |
|-----|-----------------------------------------------------------------|----------|
| B1  | Create a CHECKING or SAVINGS account for the authenticated user | M        |
| B2  | List own accounts and fetch account details                     | M        |
| B3  | Get balance (derived from ledger entries, not a mutable column) | M        |
| B4  | Close an account (only with zero balance)                       | S        |
| B5  | Account status: ACTIVE, FROZEN, CLOSED, enforced on postings    | S        |

### Epic C: Transactions (ledger-style)

| ID  | Requirement                                                                                  | Priority |
|-----|----------------------------------------------------------------------------------------------|----------|
| C1  | Deposit and withdrawal posted as balanced debit/credit entries against a system/cash account | M        |
| C2  | Transfer between two accounts as one atomic, balanced posting                                | M        |
| C3  | Idempotency-Key header on every command; a retry never double-posts                          | M        |
| C4  | Insufficient-funds rule for withdrawals and transfers                                        | M        |
| C5  | Transaction history with pagination and filters; get transaction by ID                       | M        |
| C6  | Transaction status tracking (PENDING, COMPLETED, FAILED, REVERSED)                           | S        |
| C7  | Reversal through a compensating transaction (never update or delete)                         | S        |
| C8  | Account statement for a date range                                                           | C        |

### Epic D: Events and notifications

| ID  | Requirement                                                                          | Priority |
|-----|--------------------------------------------------------------------------------------|----------|
| D1  | Every committed posting writes an outbox row in the same DB transaction              | M        |
| D2  | An outbox relay publishes events to Kafka at least once                              | M        |
| D3  | notification-service consumes events idempotently and sends an email (dev SMTP sink) | M        |
| D4  | Low-balance alert                                                                    | C        |
| D5  | Dead-letter topic for poison messages with a retry policy                            | S        |

### Epic E: Developer and operator experience

| ID  | Requirement                                                                | Priority |
|-----|----------------------------------------------------------------------------|----------|
| E1  | One command starts the full local environment (Docker Compose)             | M        |
| E2  | OpenAPI documentation per service                                          | S        |
| E3  | Health and readiness endpoints (Actuator), JSON logs with a correlation ID | M        |
| E4  | Rate limiting at the gateway (Redis-backed)                                | S        |
| E5  | Circuit breaker (Resilience4j) on one synchronous inter-service call       | S        |

## 6. Non-functional requirements

- **Consistency:** no lost or duplicate postings under concurrent
  requests (proven by a concurrency test).

- **Integrity invariant:** for every transaction, the sum of debits
  equals the sum of credits. Entries are append-only.

- **Money handling:** BigDecimal or integer minor units; one currency
  per transaction in P0; no floating point.

- **Security:** BCrypt password hashing, short-lived JWTs, secrets only
  via environment variables, validation on every input.

- **Testability:** unit tests (JUnit 5, Mockito) plus integration tests
  (Testcontainers for Postgres and Kafka).

- **Observability:** Actuator metrics exposed in Prometheus format,
  correlation ID propagated across HTTP and Kafka headers.

- **Kubernetes-readiness (for P1):** 12-factor configuration, stateless
  services, graceful shutdown, liveness and readiness probes.

- **Documentation:** README, architecture diagram, and at least three
  ADRs.

- **Performance:** no numeric targets in P0. A k6 baseline arrives in P1
  and SLOs are set from measured data.

## 7. Proposed components (starting hypothesis, to be challenged)

| Component            | Responsibility                                                          | Owns (data)                                                   |
|----------------------|-------------------------------------------------------------------------|---------------------------------------------------------------|
| api-gateway          | Routing, JWT validation, rate limiting, correlation ID                  | none (Redis for rate limits)                                  |
| account-service      | Users, authentication, account lifecycle and status                     | users, accounts schema                                        |
| transaction-service  | Ledger: postings, balances, idempotency, history, outbox                | ledger_entries, transactions, idempotency_keys, outbox_events |
| notification-service | Consumes events, sends emails, deduplicates                             | processed_events, notification_log                            |
| Infrastructure       | Postgres (schema per service), Redis, Kafka (KRaft), Mailpit (dev SMTP) |                                                               |

**Differences from the original guide:** three services instead of six,
no Eureka, no Zookeeper, Java 21, and ledger-style entries instead of a
mutable balance column.

## 8. Domain model sketch

- **User:** id, email, passwordHash, role, createdAt.

- **Account:** id, ownerId, type (CHECKING \| SAVINGS \| SYSTEM),
  currency, status, createdAt.

- **Transaction:** id, type (DEPOSIT \| WITHDRAWAL \| TRANSFER \|
  REVERSAL), status, idempotencyKey, reversalOf, createdAt.

- **LedgerEntry:** id, transactionId, accountId, direction (DEBIT \|
  CREDIT), amountMinor, currency, createdAt (immutable).

- **OutboxEvent:** id, aggregateId, topic, payload, createdAt,
  publishedAt.

- **IdempotencyRecord:** key, requestHash, responseRef, createdAt.

**Event catalog (topic naming: domain.event-type):** account.created,
account.closed, transaction.posted, transaction.failed,
transaction.reversed, notification.send. Consumer groups follow
service-name-group.

## 9. API sketch (v1, via gateway)

POST /api/v1/auth/register  
POST /api/v1/auth/login  
POST /api/v1/accounts  
GET /api/v1/accounts  
GET /api/v1/accounts/{id}  
GET /api/v1/accounts/{id}/balance  
DELETE /api/v1/accounts/{id}  
POST /api/v1/transactions/deposits (Idempotency-Key)  
POST /api/v1/transactions/withdrawals (Idempotency-Key)  
POST /api/v1/transactions/transfers (Idempotency-Key)  
POST /api/v1/transactions/{id}/reversal  
GET /api/v1/transactions?accountId=&page=  
GET /api/v1/transactions/{id}

Standard response envelope with success, data, error{code,message} and
timestamp, as defined in the original project guide.

## 10. Tech stack

- **Language and framework:** Java 21, Spring Boot 3.x, Spring Security
  (JWT), Spring Data JPA, Spring Cloud Gateway.

- **Data and messaging:** PostgreSQL 15+, Flyway, Redis 7, Apache Kafka
  3.x in KRaft mode.

- **Resilience:** Resilience4j.

- **Quality:** JUnit 5, Mockito, Testcontainers, GitHub Actions.

- **Local environment:** Docker, Docker Compose, Mailpit.

- **Conventions:** constructor injection,
  should\[ExpectedBehavior\]When\[Condition\] test names, conventional
  commits, main / develop / feature/\* / fix/\* branches.

## 11. Repository structure

banking-core/  
├── api-gateway/  
├── account-service/  
├── transaction-service/  
├── notification-service/  
├── docker-compose-infra.yml \# Postgres, Redis, Kafka, Mailpit  
├── docker-compose.yml \# infra + services  
├── docs/ (architecture.md, adr/, diagrams/)  
├── .github/workflows/ci.yml  
└── README.md

## 12. Delivery plan (about 6 weeks, estimates)

| Week | Focus                    | Deliverables                                                                                                                                |
|------|--------------------------|---------------------------------------------------------------------------------------------------------------------------------------------|
| 1    | Foundations              | Repo, conventions, infra compose, CI skeleton, ADR-001 (service boundaries), account-service skeleton with Flyway and a Testcontainers test |
| 2    | Identity and accounts    | Register/login with JWT, account CRUD, derived balance, unit and integration tests                                                          |
| 3    | Ledger core              | Deposit, withdrawal, transfer as balanced postings, idempotency, insufficient-funds rule, history queries, ADR-002 (ledger model)           |
| 4    | Events                   | Outbox table and relay, Kafka topics, notification-service consumer with deduplication, DLQ, reversal, ADR-003 (Outbox vs dual-write)       |
| 5    | Edge and resilience      | Gateway with JWT validation and Redis rate limiting, circuit breaker on one call, correlation ID, Actuator metrics, OpenAPI                 |
| 6    | Hardening and publishing | Concurrency tests, README and architecture diagram, CI polish, Kubernetes-readiness checklist, publish on GitHub                            |

**Parallel learning (light touch):** Kubernetes on a local kind cluster
from week 3. Everything else waits for P1.

## 13. Definition of Done (P0)

- All **Must** requirements implemented and demonstrable via a
  documented end-to-end flow.

- CI runs unit and integration tests on every PR and passes.

- A concurrency test proves no double-spend and no lost update under
  parallel requests.

- README with quick start, architecture diagram, service table and a
  "design decisions" section.

- At least three ADRs committed.

- The local environment starts with one command and a smoke test passes.

- No unmeasured performance claims anywhere.

## 14. Risks and mitigations

| Risk                                       | Mitigation                                                                                                  |
|--------------------------------------------|-------------------------------------------------------------------------------------------------------------|
| Scope creep (six services, extra patterns) | Freeze scope at this brief; changes need an ADR                                                             |
| Tutorial drift without shipping            | Publish at week 6 regardless; later tools arrive as small PRs                                               |
| Over-engineering the Saga                  | Use a single local ACID posting for transfers; add choreography only where a real cross-service step exists |
| Time overrun                               | Cut Should and Could items first; re-baseline after week 2                                                  |
| Dual-write bugs between DB and Kafka       | Transactional Outbox from day one                                                                           |

## 15. Open questions for the architecture discussion

1.  **Ledger ownership:** my starting hypothesis is that
    transaction-service owns the ledger and balances, while
    account-service owns identity, ownership and status. The alternative
    is balances in account-service with a debit/credit Saga across
    services. Which better serves the learning goals and the P1 ledger?

2.  **Transfer flow:** a single local ACID posting versus an
    orchestrated or choreographed Saga. Where does a Saga genuinely add
    value in P0?

3.  **Account validation:** a synchronous call from transaction-service
    to account-service (circuit breaker) versus a locally cached
    projection fed by events.

4.  **Outbox relay:** polling publisher versus change-data-capture
    (Debezium). Which is right for P0 and which for P1?

5.  **Auth boundary:** where are tokens issued and validated, and how is
    identity propagated to downstream services?

6.  **Database topology:** one Postgres instance with a schema per
    service versus separate instances, and what this means for P1 on
    RDS.

7.  **CQRS:** is a separate read model needed in P0, or is a separate
    query package sufficient?

8.  **Money model:** minor units (long) versus BigDecimal, and
    multi-currency handling.

9.  **Consistency of balance reads:** derived on read versus a
    maintained balance snapshot with optimistic locking.

10. **Testing:** the boundary between service-level integration tests
    and a cross-service end-to-end test in CI.

## 16. Hooks for P1 and P2

- **P1:** harden the ledger (invariants, reconciliation), containerise
  for Kubernetes, add Terraform, EKS, ArgoCD, Prometheus/Grafana, SLOs
  and k6 baselines.

- **P2:** the transaction.posted events feed the AI compliance copilot;
  synthetic transaction data comes from P0.

## 17. Kickoff prompt for the new chat

> Act as a Staff Engineer and Product Owner. Attached is the project
> brief for **P0 Banking Core** (a Java 21 / Spring Boot microservices
> banking system that will evolve into a ledger on a Kubernetes platform
> in P1 and an AI compliance copilot in P2). I am a backend engineer
> with 6+ years of experience who wants to refresh core skills while
> building a portfolio-grade repo for Platform Engineer and FDE roles.
>
> Do the following in order, one step at a time, and wait for my
> confirmation before moving on:

1.  Challenge the requirements and the open questions in section 15,
    then recommend an architecture with trade-offs.

2.  Produce a C4-style diagram, ADR drafts and a Kafka topic and event
    contract.

3.  Scaffold in small increments with tests, a README and CI, starting
    with week 1 of the plan.

> Rules: use my stack by default, keep answers concise, give simple code
> examples, favour AI-native and portfolio-grade choices, push back
> honestly where I am over-scoping, and give official links for key
> claims.

## 18. References

- Spring Boot: https://docs.spring.io/spring-boot/

- Spring Security JWT resource server:
  https://docs.spring.io/spring-security/reference/servlet/oauth2/resource-server/jwt.html

- Spring Cloud Gateway:
  https://docs.spring.io/spring-cloud-gateway/reference/

- Testcontainers: https://testcontainers.com/

- Flyway: https://documentation.red-gate.com/flyway

- Transactional Outbox:
  https://microservices.io/patterns/data/transactional-outbox.html

- Saga pattern: https://microservices.io/patterns/data/saga.html

- Idempotent requests (Stripe):
  https://docs.stripe.com/api/idempotent_requests

- Kafka KRaft: https://kafka.apache.org/documentation/#kraft

- Resilience4j: https://resilience4j.readme.io/

- Ledgers primer:
  https://www.moderntreasury.com/accounting-for-developers
