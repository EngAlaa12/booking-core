# Architecture Decision Records

Each consequential architecture choice is recorded here. Drafts are marked
**Proposed**; only **Accepted** records describe agreed decisions. An ADR
records intent: check the code for what is actually implemented.

| ADR | Title | Status | Date |
|---|---|---|---|
| [0001](0001-service-boundaries.md) | Service boundaries and data ownership | Accepted | 2026-12-03 |
| [0002](0002-account-validation.md) | Account validation from transaction-service | Accepted | 2026-12-03 |
| [0003](0003-api-errors.md) | API success and error format | Accepted | 2026-12-03 |
| [0004](0004-account-model.md) | Customer account model | Proposed | 2026-12-11 |
| [0005](0005-user-status-recheck.md) | Re-checking user status on authenticated requests | Proposed | 2026-12-11 |

## Template

Copy this into `NNNN-short-title.md`:

```markdown
# ADR-NNNN: Title

- **Status:** Proposed | Accepted | Superseded by ADR-XXXX
- **Date:** YYYY-MM-DD

## Context
The problem, the forces at play and the constraints.

## Decision
What we will do.

## Alternatives
Options considered and why they were not chosen.

## Consequences
What becomes easier, what becomes harder, and the follow-up work.
```
