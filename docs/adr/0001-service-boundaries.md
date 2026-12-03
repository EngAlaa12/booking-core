# ADR-0001: Service boundaries and data ownership

- **Status:** Accepted
- **Date:** 2026-12-03

## Context

P0 must show microservice skills without the overhead of the original guide's
six services, Eureka and Zookeeper (brief §3, §7). It also has to evolve into
P1, which deploys to Kubernetes with managed databases (RDS), without a
rewrite. Banking invariants (balanced, append-only ledger entries and atomic
postings) are easiest to protect when one service owns all the money data.

The brief's domain model lists `SYSTEM` as an account type (§8). Deposits and
withdrawals (C1) need a counter-account (cash or clearing) so that every
transaction stays balanced. Customers never own those accounts.

## Decision

- **Services:** three services plus a gateway, as modules of one Maven
  multi-module repository:
  - `api-gateway`
  - `account-service`
  - `transaction-service`
  - `notification-service`
- **Ownership:**

  | Service | Owns |
  |---|---|
  | api-gateway | No business data (Redis is used only for rate limiting) |
  | account-service | Users, authentication, customer accounts and their lifecycle/status |
  | transaction-service | Ledger entries, transactions, balances, idempotency records, outbox |
  | notification-service | Processed events, notification log |

- **One database per service.** Each service has its own database and owner
  role, and no service reads another service's database. In P0 the three
  databases share one local Postgres instance (`docker/postgres-init/`). In P1
  they can move to separate instances without changing code.
- **System/cash accounts are ledger-only accounts inside
  transaction-service.** They are created by transaction-service migrations,
  are not customer accounts, and are not exposed through account-service.
  `SYSTEM` is therefore not an account-service account type.

## Alternatives

- **Six services, as in the original guide.** More deployment and coordination
  work, with no extra learning value for P0.
- **One shared database or schema.** Simpler joins, but it hides coupling
  between services and makes the P1 split a migration rather than a
  configuration change.
- **System accounts in account-service (type `SYSTEM`).** This would keep
  every account in one table. However, every deposit and withdrawal would
  then depend on account-service for an account that customers never own, and
  ledger-internal accounts would leak into the customer-facing model.
- **Balances in account-service with a debit/credit Saga.** Rejected for P0:
  it spreads one atomic posting across two services and needs compensation
  logic (brief §14, "Over-engineering the Saga").

## Consequences

- A transfer is a single local ACID transaction in transaction-service.
- There are no cross-database joins. transaction-service needs another way to
  learn who owns an account and its status (see
  [ADR-0002](0002-account-validation.md)).
- Endpoints that combine data from two services, such as the brief's
  `GET /accounts/{id}/balance`, need a routing or composition decision before
  they are built.
- A shared Postgres instance is a single point of failure in P0. This is
  acceptable for local development; P1 revisits topology.

## References

- Database per service: https://microservices.io/patterns/data/database-per-service.html
- Saga: https://microservices.io/patterns/data/saga.html
- Project brief: [`docs/context/p0-brief.md`](../context/p0-brief.md) §3, §7, §8, §14, §15 Q1, Q6
