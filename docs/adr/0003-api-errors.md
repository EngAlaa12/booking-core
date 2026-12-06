# ADR-0003: API success and error format

- **Status:** Accepted
- **Date:** 2026-12-03

## Context

The brief (§9) proposes a response envelope with `success`, `data`,
`error{code,message}` and `timestamp`. Stage 1 instead returns plain DTOs on
success and a custom `ApiErrorResponse` (timestamp, status, error, message,
path) on failure. The format should be settled before Stage 2 adds more
endpoints, because changing it later breaks clients.

## Decision

- **Success:** return plain resource DTOs, with the HTTP status carrying the
  outcome (201 Created, 200 OK, and so on). No `success`/`data` wrapper.
- **Errors:** return RFC 9457 Problem Details (`application/problem+json`)
  using Spring's `ProblemDetail`, from every error path:
  - controller exceptions (`@RestControllerAdvice`);
  - the Spring Security 401 entry point;
  - the Spring Security 403 access-denied handler.
- **Standard members:** `type`, `title`, `status`, `detail` and `instance`.
  Extra members are allowed where useful, such as a field-error list for
  validation failures.
- **Error detail:** unexpected errors return a generic detail and never
  expose exception messages or stack traces.
- **Supersedes** the envelope in brief §9.

## Alternatives

- **The brief's envelope.** Adds a non-standard wrapper that duplicates what
  HTTP status codes already say, and every client must unwrap it.
- **Keep `ApiErrorResponse`.** It works, but it is a custom format; RFC 9457
  is a standard with direct Spring support.

## Consequences

- One documented error format across services, which the gateway can also
  produce later.
- **Breaking change for Stage 1:** existing error bodies change. The
  migration is a separate commit (Step 4a of the 2026-12-03 plan), and
  `ApiErrorResponse` will be removed.
- Clients branch on the HTTP status, and on `type` for domain errors once
  specific problem types are defined. P0 can start with `about:blank` plus a
  clear `title`.

## References

- RFC 9457, Problem Details for HTTP APIs: https://www.rfc-editor.org/rfc/rfc9457
- Spring MVC error responses: https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-ann-rest-exceptions.html
- Project brief: [`docs/context/p0-brief.md`](../context/p0-brief.md) §9
