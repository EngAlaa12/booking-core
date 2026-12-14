# Problem types

Every error is an RFC 9457 problem detail (`application/problem+json`,
[ADR-0003](../adr/0003-api-errors.md)). Most use `type: about:blank`, where
the HTTP status and `title` carry the meaning. The problems below have a
stable `type` URI, so clients can branch on it without parsing text.

The URIs use the `tag:` scheme ([RFC 4151](https://www.rfc-editor.org/rfc/rfc4151)),
which RFC 9457 §3.1.1 allows for identifiers that are not meant to be
fetched. The convention is recorded in
[ADR-0004](../adr/0004-account-model.md) decision 5. A published value never
changes. In code: `account-service/.../common/error/ProblemTypes.java`.

| `type` | Status | `title` | Meaning | Client action |
|---|---|---|---|---|
| `tag:engalaa12.github.io,2026:problems/duplicate-account` | 409 | Account already exists | The caller already has a non-CLOSED (ACTIVE or FROZEN) account with this `type` and `currency`. No account was created. | Do not retry. Use the existing account (`GET /api/v1/accounts`). A retry of a create that already succeeded lands here too. |
| `tag:engalaa12.github.io,2026:problems/unsupported-currency` | 422 | Unsupported currency | `currency` is well-formed but unknown or inactive. No account was created. | Do not retry with the same code. Choose a supported currency (AED, USD today). |
