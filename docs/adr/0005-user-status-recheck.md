# ADR-0005: Re-checking user status on authenticated requests

- **Status:** Accepted (2026-12-13, with PR0 for #17; proposed 2026-12-11)
- **Date:** 2026-12-11

## Context

A signed, unexpired JWT proves who the caller was at login, not that the
user may still act.
- Login rejects non-ACTIVE users with 401.
- Authenticated endpoints do not re-check status. `/me` returns 200 for a
  DISABLED user (`AuthService.currentUser`).
- Access tokens live 15 minutes by default (`JWT_ACCESS_TOKEN_TTL`).

Stage 2 adds the first authenticated writes. Issue #17 asks for this
decision first.

## Decision

- **account-service** checks the caller's status on **every authenticated
  endpoint, reads included**.
  - One shared service-layer check (not per controller) loads the user by the
    token subject.
  - User missing → **401**, as `/me` does today: the token has outlived its
    user.
  - User present but not ACTIVE → **403** `application/problem+json` with the
    title "User not active".
- **Other services** re-check only on writes and money operations.
  - They do it through the [ADR-0002](0002-account-validation.md) validation
    call. Its contract also returns the owner's status and fails closed.
  - Reads in other services rely on token expiry.

## Alternatives

- **401 for an inactive user.**
  - 401 means "authenticate first", but the identity here is valid. A 401
    could make a client re-authenticate in a loop; 403 states the actual
    reason.
  - Login keeps its generic 401, so it does not reveal whether an account
    exists or is disabled.
- **Check in a security filter or JWT converter.**
  - Covers every endpoint automatically.
  - But it puts a database read inside the security filter chain and moves
    domain errors out of the MVC handler path.
  - Rejected for P0.
- **Rely on a short token lifetime only.** A disabled user keeps acting until
  the token expires. Rejected for account-service; accepted for reads in
  other services.
- **Token revocation list or a "valid after" timestamp.** Stronger, but it
  adds state. Revisit with gateway token validation (A2).

## Consequences

- **Cost:** one primary-key read per authenticated request, unless the use
  case already loads the user.
- **Behavior change:** `/me` for a DISABLED user changes from 200 to 403.
  The README API table must be updated.
- **Remaining race:** a user disabled between the check and the commit can
  complete that one request. Accepted, because no API disables users today.
- **Contract change:** amends the identity part of the ADR-0002 validation
  contract, which now includes the owner's status. That part is implemented
  in Stage 3.

## References

- RFC 9110 §15.5.2 (401 Unauthorized) and §15.5.4 (403 Forbidden):
  https://www.rfc-editor.org/rfc/rfc9110
- Issue #17; [ADR-0002](0002-account-validation.md); [ADR-0003](0003-api-errors.md)
