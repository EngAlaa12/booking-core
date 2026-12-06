# Stage 1 – Identity: learning notes

The concepts behind registration, login and token protection in
`account-service`. Each section covers the concept, a real scenario, a mistake
to avoid, and three interview questions with short answers.

Code is under `account-service/src/main/java/com/alaa/banking/accountservice/`
unless a fuller path is given.

---

## 1. JWT signed with RSA, published via JWKS

**Concept.** A JWT is a signed set of claims (`sub`, `iss`, `exp`, …) that a
server can verify without a session store.
- With **RS256**, the issuer signs with a **private** key, and anyone holding
  the **public** key can verify but cannot mint tokens.
- **JWKS** (`/.well-known/jwks.json`) publishes the public keys, each tagged
  with a key ID (`kid`). Verifiers pick the right key from the token's
  header.
- In this code: `security/JwtKeyConfig.java`, `security/TokenService.java`,
  `security/JwksController.java`.

**Scenario.** P0's gateway and transaction-service must verify tokens issued
by account-service.
- With a shared HMAC secret, every verifier could also *forge* tokens, and a
  leak anywhere compromises everything.
- With RSA plus JWKS, verifiers download only public keys. Rotating the key
  means publishing the new key alongside the old one until old tokens expire.

**Mistake to avoid.** Treating "signature is valid" as "token is acceptable".
- Also check `exp`, the expected `iss` (and `aud` once there are several
  audiences), and allow only the expected algorithm.
- Keep the signing key and its `kid` stable across restarts and instances. If
  a restart creates a new key, every issued token becomes invalid at once.

**Interview questions**
1. *HS256 vs RS256: when do you choose which?*
   HS256 uses one shared secret, so it fits a single service that both issues
   and verifies. RS256 separates signing from verifying, so it fits several
   verifiers and allows public-key distribution via JWKS.
2. *JWTs are stateless. How do you revoke one?*
   Keep access tokens short-lived and rely on expiry. For urgent cases, keep a
   denylist of token IDs (`jti`) or a per-user "tokens valid after"
   timestamp, which brings back some state. Refresh tokens are stored
   server-side so they can be revoked.
3. *What is the `kid` for and how does key rotation work?*
   It tells the verifier which JWKS key signed the token. Rotation: add the
   new key to JWKS, start signing with it, and remove the old key after the
   longest token lifetime has passed.

---

## 2. BCrypt password hashing

**Concept.** BCrypt is a deliberately slow, salted password hash.
- The salt and cost factor are stored inside the hash string, so two users
  with the same password get different hashes.
- Spring's `BCryptPasswordEncoder` defaults to cost 10. Each +1 doubles the
  work.
- Passwords are never decrypted; login re-hashes the input and compares.
- In this code: `security/SecurityConfig.java` (`passwordEncoder()`) and
  `auth/AuthService.java`.

**Scenario.** A database backup leaks.
- With SHA-256, an attacker with a GPU can test billions of guesses per
  second.
- With BCrypt at a reasonable cost, the same attack is orders of magnitude
  slower, and the per-user salt defeats precomputed rainbow tables.

**Mistake to avoid.** Ignoring BCrypt's **72-byte** input limit.
- Bytes beyond 72 are ignored, or rejected, depending on the library version.
- Validate the length in **UTF-8 bytes**, not characters. One emoji is 4
  bytes.
- On login, return the same error for "unknown email" and "wrong password",
  so attackers can't discover which emails are registered.

**Interview questions**
1. *Why not SHA-256 with a salt?*
   It is designed to be fast, so brute force is cheap. Password hashing must
   be slow and tunable: BCrypt, scrypt or Argon2.
2. *How do you raise the cost factor for existing users?*
   Re-hash on the next successful login, when the plaintext is briefly
   available. Spring's `DelegatingPasswordEncoder` and `upgradeEncoding`
   support this.
3. *Why does login return 401 for both a wrong password and an unknown email?*
   Different responses (or different timing) let attackers check which emails
   are registered.

---

## 3. Flyway migrations

**Concept.** The database schema is versioned code.
- Flyway runs `V<n>__description.sql` files in order and records each one,
  with a checksum, in `flyway_schema_history`.
- Hibernate is set to `ddl-auto: validate`: it checks that entities match the
  schema but never changes the schema itself.
- In this code: `account-service/src/main/resources/db/migration/V1__create_users_table.sql`.

**Scenario.** A developer edits `V1__...sql` after it has already run in a
shared environment.
- Their laptop works because they recreated the database.
- Staging fails at startup with a checksum mismatch, because the history says
  V1 has different contents.
- The fix is a new `V2__...sql`, never an edit to an applied migration.

**Mistake to avoid.** Letting Hibernate manage the schema (`ddl-auto: update`)
anywhere that matters. It can't rename columns safely, never drops anything,
and leaves no reviewable history. Also, JPA annotations such as
`@Column(unique = true)` only describe the schema to Hibernate; **only the
database constraint enforces anything**.

**Interview questions**
1. *How do you rename a column with zero downtime?*
   Expand and contract:
   - add the new column;
   - write to both columns and backfill;
   - switch reads to the new column;
   - drop the old column in a later release.
   Each step is its own migration.
2. *Versioned vs repeatable migrations?*
   Versioned (`V`) migrations run once, in order. Repeatable (`R`) migrations
   re-run whenever their checksum changes, which suits views and functions.
3. *Why keep `ddl-auto: validate` when Flyway owns the schema?*
   It fails fast at startup if entity mappings drift from the real schema,
   instead of failing later at query time.

---

## 4. Testcontainers

**Concept.** Integration tests run against real Postgres and Kafka in
throwaway Docker containers.
- Spring Boot's `@ServiceConnection` reads each container's host and port and
  configures the datasource or broker automatically, with no hand-written
  URLs.
- In this code: `account-service/src/test/java/.../TestcontainersConfiguration.java`
  and `auth/AuthControllerTest.java`.

**Scenario.** Tests pass on H2 but production fails.
- The real schema uses a Postgres functional index (`lower(email)`) that H2
  handles differently.
- The real schema also uses `TIMESTAMP WITH TIME ZONE` and Postgres error
  codes.
- With the same Postgres version in tests as in Compose, a constraint or
  dialect bug fails in CI instead of in production.

**Mistake to avoid.** Mocking the repository to "test" a database rule.
Uniqueness, transactions, locking and constraint names only behave for real
in a real database. Also keep test contexts identical across classes, so
Spring caches one context and the containers start once rather than per class.

**Interview questions**
1. *Unit test vs integration test: where is the line?*
   Unit tests cover isolated rules quickly, with test doubles. Integration
   tests cover boundaries where the real behavior lives: SQL constraints,
   transactions, security filters, serialization and messaging.
2. *How do you keep Testcontainers suites fast?*
   - Reuse one Spring context and its containers across test classes.
   - Use small images such as `-alpine`.
   - Avoid `@DirtiesContext`.
   - Isolate data per test (unique emails) instead of restarting the
     database.
3. *What does CI need for Testcontainers to work?*
   A Docker daemon. GitHub's `ubuntu-latest` runners have one; some managed
   CI systems need Docker-in-Docker or a remote Docker host.

---

## 5. Check-then-insert race and why the unique index matters

**Concept.** "Check if the email exists, then insert" is two steps.
- Two concurrent requests can both pass the check before either inserts. This
  is a time-of-check/time-of-use race.
- `@Transactional` at Postgres's default `READ COMMITTED` isolation does not
  prevent it, because neither transaction can see the other's uncommitted
  row.
- The **unique index** (`uq_users_email` on `lower(email)`) is the only real
  guarantee. The pre-check is just a fast path for a friendly error.

**Scenario.** A user double-clicks "Sign up", or a mobile client retries after
a timeout.
- Both requests pass the existence check during the slow BCrypt hash.
- One insert wins; the other hits the unique index.
- If that violation isn't translated, the client sees a 500 for what is
  really a 409 Conflict.

**Mistake to avoid.** Two separate mistakes:
- Trusting the application-level check alone. Always back invariants with a
  database constraint, then translate *that specific* constraint violation
  (match the constraint name) into a domain error.
- Catching every `DataIntegrityViolationException` as a 409. That hides real
  bugs such as NOT NULL violations.

Also note that JPA usually flushes at **commit**, after your method returns.
Use `saveAndFlush` if you need to catch the violation inside the service.

**In this code.** `auth/RegisterService.java` keeps the existence check as
a fast path, then uses `saveAndFlush` and translates only a
`uq_users_email` violation into 409. The test
`shouldReturnOneCreatedAndRestConflictWhenSameEmailRegisteredConcurrently`
releases 8 identical sign-ups through a latch. Before the fix it observed
1 × 201 and 7 × 500; after the fix, 1 × 201 and 7 × 409.

**Interview questions**
1. *How do you make "register if email is free" safe under concurrency?*
   Rely on a unique constraint, attempt the insert, and map that constraint's
   violation to a 409. Alternatives: `INSERT … ON CONFLICT DO NOTHING` and
   check the affected row count, or `SERIALIZABLE` isolation with retries,
   which costs more.
2. *Would `SERIALIZABLE` isolation fix it? Why not use it everywhere?*
   Yes: Postgres would abort one transaction with a serialization failure.
   But that failure must be retried, and conflicts grow under load. A
   targeted constraint is cheaper and clearer.
3. *How do you test a race condition reliably?*
   - Fire N concurrent requests released together by a latch or barrier.
   - Assert on invariants: exactly one success, the rest conflicts, no 500s.
   - Run against a real database, and widen the race window naturally (here,
     the slow BCrypt hash does it).

---

## 6. Problem Details (RFC 9457) and one error path

**Concept.** RFC 9457 defines a standard JSON error body served as
`application/problem+json`: `type`, `title`, `status`, `detail` and
`instance`, plus optional extra members.
- Spring's `ProblemDetail` models it.
- Extending `ResponseEntityExceptionHandler` makes Spring MVC's own exceptions
  (malformed JSON, wrong method, unknown path) produce correct problem
  responses too.
- Security filters run *before* Spring MVC, so their 401s and 403s are passed
  to the `HandlerExceptionResolver`, giving one error format for the whole API.
- In this code: `common/error/GlobalExceptionHandler.java`,
  `RestAuthenticationEntryPoint.java` and `RestAccessDeniedHandler.java`.

**Scenario.** A client sends a truncated JSON body.
- With only a catch-all `@ExceptionHandler(Exception.class)`, the framework's
  "unreadable message" exception lands there and becomes a **500**.
- The client then retries a request that can never succeed, and the server
  pages someone for a client bug.
- With `ResponseEntityExceptionHandler`, it is a **400** with a clear problem
  body.

**Mistake to avoid.** Assuming one configured entry point covers every 401.
- In Spring Security, `oauth2ResourceServer()` has its *own* entry point for
  invalid bearer tokens.
- Unless you set it explicitly, a bad token gets a different (often empty)
  401 than a missing token.
- Test both the "no token" and "bad token" cases, and assert the body and
  content type, not just the status.

**Interview questions**
1. *Why standardise errors on RFC 9457 instead of a custom envelope?*
   Clients and tools already understand it, HTTP status stays the source of
   truth, and `type` gives machine-readable error codes without inventing a
   schema.
2. *Why can't `@RestControllerAdvice` handle Spring Security exceptions by
   itself?*
   Security runs as servlet filters before `DispatcherServlet`, so MVC never
   sees those exceptions. You either write the response in the entry point
   or delegate to the `HandlerExceptionResolver`.
3. *What must a 500 response never contain, and why?*
   Exception messages, stack traces or SQL. They leak internals (table names,
   library versions) that help attackers. Log the details server-side with a
   correlation ID instead.

---

## 7. Thin controllers: the use case lives in a service

**Concept.** A controller translates HTTP into a call, for example the JWT
`sub` claim into a `UUID`, and returns the result. The **service** owns the
use case: what to load, the rules (such as "a deleted user means 401"), and
the transaction boundary (`@Transactional(readOnly = true)`). Repositories
are used only by services.
- In this code: `auth/AuthController.java#me` and `AuthService#currentUser`.

**Scenario.** A second entry point needs the same "current user" logic, such
as a message listener or a gRPC endpoint. If the lookup and the not-found rule
live in the controller, they get copied, and the copies drift apart: one
returns 401, another 404. In a service, both reuse one tested method.

**Mistake to avoid.** Calling repositories from controllers "because it's
just a findById". The rule ends up untestable without HTTP, and transactions
end up undefined: with `open-in-view: false`, lazy loading outside a service
transaction fails at runtime.

**Interview questions**
1. *What belongs in a controller vs a service?*
   Controller: routing, input binding and validation, mapping to HTTP status
   and DTOs. Service: business rules, orchestration, transaction boundaries.
2. *Why `@Transactional(readOnly = true)` on a read?*
   It documents intent. With Hibernate, Spring sets the flush mode to
   `MANUAL`, which skips dirty checking
   ([Spring Data JPA: Transactionality](https://docs.spring.io/spring-data/jpa/reference/jpa/transactions.html)),
   and the flag is passed to the JDBC driver as a hint. It also gives lazy
   loading a defined session.
3. *What does `spring.jpa.open-in-view: false` change?*
   No session is kept open while the view or response renders, so lazy
   associations must be loaded inside the service transaction. That surfaces
   N+1 queries and layering mistakes early.
