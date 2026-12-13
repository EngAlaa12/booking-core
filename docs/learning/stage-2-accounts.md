# Stage 2 – Accounts: learning notes

The concepts behind accounts in `account-service`. Each section covers the
concept, a real scenario, a mistake to avoid, and three interview questions
with short answers.

Code is under `account-service/src/main/java/com/alaa/banking/accountservice/`
unless a fuller path is given.

---

## 1. Re-checking user status behind a valid token (PR0, #17)

**Concept.** A JWT is a signed statement about the past: "at login this was
user X, valid until `exp`".
- The signature proves the statement is genuine, not that it is still true.
- Authentication ("who is calling?") comes from the token. Whether the caller
  may still act comes from current state: the `users` row.
- account-service owns `users`, so the re-check is one primary-key read in
  its own database. In this code: `user/ActiveUserService.requireActive`,
  called first by every authenticated use case.
- **401 vs 403.** 401 means "authenticate first": the token is bad, or its
  user no longer exists. 403 means "I know who you are, and no": the user
  exists but is not ACTIVE.
- **Login stays a generic 401.** Before authentication, "account disabled"
  would confirm that the email exists.

**Scenario.** Ops disables a user at 10:01 after a fraud alert. The
attacker's access token is valid until 10:15.
- Without the re-check, the attacker can keep opening accounts, and later
  moving money, for 14 minutes after being "stopped".
- With the re-check, the next request returns 403.
- Related: a deleted user's token would hit the new `accounts.user_id`
  foreign key and fail with a 500. The re-check turns that into a 401 before
  any write.

**Mistake to avoid.**
- **Checking `status == DISABLED`.** Check `status != ACTIVE` instead, so a
  status added later (e.g. `LOCKED`) is rejected by default (fail closed).
- **Forgetting the check on a new endpoint.** A service-layer check is
  opt-in. Each new authenticated endpoint gets a "disabled user → 403" test
  (#20 and #21 list it).
- **Expecting the check to close every race.** A user disabled between the
  check and the commit can finish that one request. Closing that window needs
  a row lock, which is not worth it while no API disables users (ADR-0005).

**Interview questions**
1. *JWTs are stateless. How do you stop a disabled user before the token
   expires?*
   Re-check current state on each request where it matters (one indexed
   read), keep access tokens short-lived, and for stronger guarantees keep a
   per-user "tokens valid after" timestamp or a `jti` denylist. Each step
   trades back some statelessness for faster revocation.
2. *401 or 403 for a disabled user, and why does login differ?*
   Once authenticated, the identity is known, so 403 is accurate and stops
   the client from re-authenticating in a loop. At login the caller is not
   yet authenticated, so every failure returns the same 401. This avoids
   revealing which emails exist or are disabled.
3. *Filter, `@PreAuthorize` or service layer: where would you put the
   check?*
   A filter or JWT converter applies to every endpoint automatically, but it
   puts a database read in the security chain and its errors bypass MVC
   advice. `@PreAuthorize` is declarative but surfaces a generic
   `AccessDeniedException`. A service-layer method is explicit, easy to
   unit-test and reuses the loaded user, but each use case must remember to
   call it. Here the third option was chosen (ADR-0005), with a test per
   endpoint as the guard.

**Mistake to avoid (found in review):** an identical response body is not
enough to stop enumeration. `login` returns the same 401 for an unknown email,
a disabled user and a wrong password, but only the wrong password pays the
BCrypt cost. The response time still reveals which case it was. The fix is
to do the same work on every path, for example by matching against a dummy
hash. This gap predates PR0 and is tracked as a proposed follow-up.

---

## To study (LEARN(stage2))

Alaa asked the agent to write these core pieces in Stage 2. Each is marked
`LEARN(stage2)` in the code. Study them after the stage.

### 1. Partial unique index: one open account per (user, currency, type)

- **Where:** `account-service/src/main/resources/db/migration/V3__create_accounts_table.sql:23`
  (`uq_accounts_owner_currency_type_open`).
- **Concept:** a unique index that covers only some rows, here
  `WHERE status <> 'CLOSED'`. Uniqueness then applies only to open accounts.
- **Why this solution:**
  - Only the database sees every concurrent insert. Two requests that both
    pass a "no account yet" check still collide on the index, and the
    second one waits for the first transaction, then fails. The service
    turns that failure into 409.
  - The predicate names the one status that frees the slot (CLOSED), so
    FROZEN and any status added later are treated as open by default.
- **A wrong alternative:** `WHERE status = 'ACTIVE'`. A FROZEN account would
  stop blocking, so a user could open a second CHECKING/AED account beside a
  frozen one. Every new status would also be unprotected until someone
  remembered to add it to the predicate.

### 2. AccountService.create: check order and translating the race into 409

- **Where:** `account-service/src/main/java/com/alaa/banking/accountservice/account/AccountService.java:41`
  (`create`, `isDuplicateAccountViolation`).
- **Concept:** a write use case checks *who* first (`requireActive`), then
  *what* (the currency is known and active), then writes. The database
  decides uniqueness. `saveAndFlush` forces the INSERT inside the
  `try`, so a violation of the partial unique index can be caught and turned
  into `DuplicateAccountException` (409). Any other integrity error is
  rethrown unchanged, so it surfaces as a 500.
- **Why this solution:**
  - A disabled user learns nothing about currencies or existing accounts.
    The 403 comes before any other answer.
  - There is no "already exists?" pre-check. It would not stop two concurrent
    requests, and the index path must be handled anyway. With no pre-check
    there is one code path, and the 8-request race test exercises it.
  - The match is on the constraint *name*. SQLState 23505 only says "some
    unique violation", not which index.
- **A wrong alternative:** the same `try/catch`, but with `save()` instead of
  `saveAndFlush()`. Hibernate sends the INSERT only at commit, which happens
  after `create` has returned. The catch block never sees the violation. It
  surfaces as a plain integrity error, the catch-all handler turns it into a
  500, and a double-click shows the client a server error instead of 409.
