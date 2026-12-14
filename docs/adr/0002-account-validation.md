# ADR-0002: Account validation from transaction-service

- **Status:** Accepted
- **Date:** 2026-12-03

## Context

Before posting, transaction-service must know that an account exists, that
the caller owns it (or may debit it) and that its status allows the posting
(B5). Under [ADR-0001](0001-service-boundaries.md) that data belongs to
account-service, and services cannot read each other's databases.

The brief (E5) also asks for one circuit breaker on a synchronous
inter-service call.

## Decision

- **P0:** transaction-service calls account-service synchronously over HTTP
  before each posting, through a Resilience4j circuit breaker (via Spring
  Cloud Circuit Breaker).
- **Fail closed:** if account-service is unavailable, the call times out or
  the breaker is open, the posting is rejected with a clear error and nothing
  is written. Money never moves without validation.
- **P1:** replace or supplement the call with a local projection of account
  data, fed by account events through an outbox.

## Alternatives

- **Event-fed projection now.** This removes the runtime dependency, but it
  needs an outbox in account-service, event contracts and handling of
  eventual consistency (for example, an account frozen a moment ago may still
  look ACTIVE). That is too much for P0 and is better learned in P1.
- **Trust identifiers from the client or gateway without checking.** This is
  unsafe, because ownership and status would never be enforced.
- **Shared database read.** Violates ADR-0001.

## Consequences

- **Availability coupling:** postings are only as available as
  account-service. The breaker limits the damage (fail fast instead of piling
  up threads) but does not remove the dependency.
- **Latency:** every posting adds one network call.
- **Satisfies E5** with a real, justified use of a circuit breaker.
- **Open (Stage 3):** a check-then-post race remains. An account can be
  frozen or closed between the validation call and the ledger commit, so
  closing an account while a posting is in flight needs a design (for
  example, status re-check rules or a "closing" state). This is unresolved.
- **Open:** how identity is propagated (gateway-verified JWT versus an
  internal service token) is still decided separately.
- **Owner status (added 2026-12-13):** the validation response also carries
  the account owner's user status, so postings fail for a non-ACTIVE owner.
  account-service itself re-checks the caller on every authenticated
  endpoint. See [ADR-0005](0005-user-status-recheck.md); the transaction-service
  side is implemented with the Stage 3 ledger.

## References

- Spring Cloud Circuit Breaker: https://docs.spring.io/spring-cloud-circuitbreaker/reference/
- Resilience4j CircuitBreaker: https://resilience4j.readme.io/docs/circuitbreaker
- Project brief: [`docs/context/p0-brief.md`](../context/p0-brief.md) E5, §15 Q3
