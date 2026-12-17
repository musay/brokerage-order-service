# Brokerage Order Service

A backend API that lets brokerage employees (the admin) place, list, cancel and match stock orders.
The bonus objectives are implemented: customers can log in and act on their own account, and the admin can match orders.

| | |
|---|---|
| **Stack** | Java 21, Spring Boot 4, Spring Security, JPA (Hibernate), H2 with Flyway, springdoc OpenAPI |
| **Quality** | 185 tests (unit, slice, integration, concurrency, architecture, spec traceability), 99% line coverage, with a gate in the build, example CI on GitHub Actions |
| **Docs** | [Specification](docs/spec.md) (rules, acceptance criteria, assumptions; [why it is this detailed](#why-the-spec-is-this-detailed)), [7 ADRs](docs/adr),[change proposals](docs/changes), working agreement file, Swagger UI, [`requests.http`](requests.http) |

## Quick start

You need JDK 21 or newer. Maven isn't needed because the wrapper downloads it.

```bash
./mvnw spring-boot:run          # windows: .\mvnw.cmd spring-boot:run
```

Or with Docker, which needs no JDK:

```bash
docker build -t brokerage-order-service .
docker run -p 8080:8080 brokerage-order-service
```

Then open **http://localhost:8080/swagger-ui.html** and click the Authorize button or use the calls in [`requests.http`](requests.http).

The app starts with demo data (the demo profile, active by default):

| User | Password | Role | Customer id | Holdings |
|---|---|---|---|---|
| `admin` | `admin123` | admin: every customer, matching | - | - |
| `alice` | `alice123` | customer | 1 | 100,000 TRY, 500 THYAO |
| `bob` | `bob123` | customer | 2 | 50,000 TRY, 1,000 GARAN |

The admin credential comes from configuration. Override it with `APP_ADMIN_USERNAME` and
`APP_ADMIN_PASSWORD`.

## Build and test

| Command | What it runs |
|---|---|
| `./mvnw test` | Unit and slice tests (`*Test`), in seconds |
| `./mvnw verify` | Everything: also the integration and concurrency tests (`*IT`), the architecture rules and the coverage gate (≥ 90% lines, ≥ 80% branches) |

The coverage report is written to `target/site/jacoco/index.html`.

## Key decisions

1. **Reservation through `usableSize`.** Placing an order reserves, canceling releases and matching
   settles. The whole balance table lives in two domain classes, `Order` and `Asset`, so it can be
   read and unit-tested in one place. -> [ADR-0002](docs/adr/0002-money-and-reservation-model.md)
2. **Balances can't be overdrawn under concurrency.** The check and the update share one row lock,
   locks are always taken in the same global order, and database `CHECK` constraints are the last line
   of defense. `ConcurrencyIT` fires 20 orders at once at a balance that covers 10; exactly 10 succeed.
   I also confirmed that this test **fails when the lock is removed**.
   -> [ADR-0003](docs/adr/0003-concurrency-control.md)
3. **Matching records an execution the exchange has already made,** at the order's own price, one order
   per transaction. An order that can't be matched is listed as rejected and the others are still
   matched. Customers' BUY and SELL orders aren't paired against each other.
   -> [ADR-0004](docs/adr/0004-order-matching-semantics.md)
4. **Ownership is in the URL.** Resources live under `/customers/{customerId}`, all access rules sit in
   one place and deny by default, and another customer's order returns 404 so ids can't be probed.
   -> [ADR-0005](docs/adr/0005-authentication-and-authorization.md)
5. **Pragmatic layering, not full hexagonal architecture.** Domain rules are isolated and the
   dependency directions are enforced by ArchUnit, without ports and mappers that nothing needs yet.
   -> [ADR-0001](docs/adr/0001-pragmatic-layering-over-full-hexagonal.md)
6. **Orders are accepted synchronously.** Placing an order reserves funds and answers in one
   transaction, so the client gets a definite `201` or `422`, never "accepted now, rejected later".
   `PENDING` is the hand-off point. Async processing belongs at the exchange, event and scheduling
   boundaries, and it can be added there without changing how orders are accepted.
   -> [ADR-0006](docs/adr/0006-synchronous-order-acceptance.md)
7. **A retry can't place an order twice.** With an optional `Idempotency-Key` header, a repeated
   request returns the original order and reserves nothing. The key is stored in the same transaction
   as the order, and a unique constraint decides races. `ConcurrencyIT` sends 10 identical requests at
   once and gets one order back from all of them.
   -> [ADR-0007](docs/adr/0007-idempotent-order-placement.md), built through
   [CP-0001](docs/changes/0001-idempotent-order-placement.md)

Where the case study left a question open, the answer is written down as an assumption in
[spec section 6](docs/spec.md#6-assumptions-and-interpretations): which kind of matching the endpoint
does, whether delete is a soft cancel, whole shares, half-open date ranges, and others.

## Why the spec is this detailed

[`docs/spec.md`](docs/spec.md) and the ADR files may seem huge. That is more than a take-home strictly needs, and it is deliberate: this is how
I work, and how I would have a team work.

- **Open questions become decisions someone can review.** The brief doesn't say whether matching
  pairs customers' BUY and SELL orders inside the broker or records an execution the exchange has
  already made. Nor does it say whether deleting an order removes it, or whether shares can be
  fractional. Each answer is written
  down as an assumption (`A-n`), so a reviewer can disagree with one line of the spec instead of
  finding the behaviour in the code.
- **Every rule can be checked.** Rules have ids, acceptance criteria name the rules they cover, and
  test names cite both (`AC-12 (BR-14): ...`). Whether a rule is tested is a search, not a code read,
  and the build fails if a rule or criterion has no test (`SpecTraceabilityTest`). Line coverage shows
  that the code ran; the ids show which tests cover each requirement.
- **It makes AI-assisted work reviewable.** A coding agent fills every gap with a plausible guess. A
  precise spec leaves fewer gaps, and the ids let me review the agent's output rule by rule. People
  make the decisions; the agent implements them.
- **Product and QA can read it.** Acceptance criteria are Given / When / Then with real numbers, so a
  product manager can approve the behaviour and QA can turn each row into a test case without reading
  Java.
- **In a brokerage, "it depends" is a defect.** Reservations, matching, concurrent requests and
  retries each have a rule, because an ambiguity there ends up as a wrong balance.
- **It scales past one person.** A new teammate reads the spec in about 10 minutes and knows what
  "correct" means. Changes arrive as reviewed proposals, so the spec stays true as the code changes.
  For example, [CP-0001](docs/changes/0001-idempotent-order-placement.md), is so detailed and shows one change going from proposal to
  code.

The detail has a limit: the spec says what the system does, not how it is built. Class names, the
locking strategy and other design choices live in the [ADRs](docs/adr), and the spec stays short
enough to read in one sitting.

## API

See http://localhost:8080/swagger-ui.html or requests.http file.

## Domain rules

`size` is what the customer owns, and `usableSize` is what is free to commit. The difference is
reserved by pending orders. TRY is an ordinary asset row.

| | BUY `size` shares at `price` | SELL `size` shares at `price` |
|---|---|---|
| **Place** | TRY.usable −= size x price | asset.usable −= size |
| **Cancel** | TRY.usable += size x price | asset.usable += size |
| **Match** | TRY.size −= size x price; asset.size and usable += size | asset.size −= size; TRY.size and usable += size x price |

An order is rejected if the usable balance can't cover it. **Invariant: `0 ≤ usableSize ≤ size`**,
enforced both in `Asset` and by database constraints. Only PENDING orders can be canceled or matched;
MATCHED and CANCELED are final. All the rules are numbered in [docs/spec.md](docs/spec.md).

## Architecture

```
src/main/java/com/brokerage/
├── order/       api - application (OrderService, OrderMatchingService) - domain - infrastructure
├── asset/       api - application - domain (Asset: reserve / release / consumeReserved / credit) - infrastructure
├── customer/    application - domain - infrastructure
├── security/    SecurityConfig, CustomerAccessPolicy, user details, 401/403 handling
└── common/      error codes, Problem Details handler, paging, clock and OpenAPI config
src/main/resources/db/   migration/ (schema, CHECK constraints) - demo/ (seed data)
```

`ArchitectureTest` enforces these boundaries:
- the layers point inward, and controllers never reach repositories;
- the domain has no Spring dependency;
- the features don't form cycles (`order -> asset -> customer`);
- repositories live in `infrastructure`.

## Testing strategy

| Level | What it proves | Tests |
|---|---|---|
| Domain unit | The balance table, the lifecycle, invariants, exact arithmetic | `OrderTest`, `AssetTest`, `OrderSearchCriteriaTest` |
| Service unit (Mockito) | Orchestration, lock order, one transaction per matched order | `OrderServiceTest`, `OrderMatchingServiceTest`, `AssetServiceTest` |
| Web slice | Validation, status codes, the error format | `OrderControllerTest`, `OrderMatchingControllerTest`, `AssetControllerTest` |
| Persistence | Real queries, the half-open date range, paging, `CHECK` and unique constraints | `OrderSearchTest`, `AssetPersistenceTest`, `IdempotencyRecordPersistenceTest` |
| Security | The access policy, and the full access matrix with real BCrypt credentials | `CustomerAccessPolicyTest`, `AccessControlIT` |
| End to end | The acceptance criteria over HTTP | `OrderLifecycleIT` |
| Concurrency | No overdraft, exactly one winner, no deadlock, one order per idempotency key | `ConcurrencyIT` |
| Architecture | The ADR-0001 boundaries | `ArchitectureTest` |
| Spec Traceability | Every active rule and acceptance criterion is named by a test, and tests name only ids the spec has | `SpecTraceabilityTest` |

## Known limitations

- **Storage:** the H2 database lives in memory, so data is lost on restart. Locking was verified on
  H2 only.
- **Credentials:** the admin has a demo default (`admin123`) unless the environment variables are set.
  Basic auth needs TLS anywhere outside localhost.
- **Concurrent matches:** when two match requests create the same new holding at the same moment, one
  of the two orders is rejected with `CONCURRENT_UPDATE`. Matching it again succeeds.
- **Partly applied match requests:** a match request can book some orders and reject others, and
  after an unexpected `500` the response doesn't say which orders were matched before it. Resending
  the request shows it: those orders come back rejected with `ORDER_NOT_PENDING`.
- **Retries:** only placements that send an `Idempotency-Key` are protected; a client that retries
  without one may place the order twice. The header is optional only because the case study's
  request has none; production would require it (see above). Keys are kept indefinitely for now.
- **Timestamps:** use `Z` in date-range parameters, or encode `+` as `%2B` for offsets.

## Deliberately not built

| Not built | Why not |
|---|---|
| Full hexagonal architecture | No second adapter to justify ports and mappers |
| Events, an outbox | No consumers exist in this scope (see below for when) |
| Asynchronous order processing (queues, `@Async`) | Placing an order must answer whether the funds were reserved; async belongs at the exchange and event boundaries |
| Deposits, withdrawals, customer management | Not in the case study; balances are seeded. |
| Partial fills, fees, market hours, an instrument catalog | The case study defines none of these; they are listed as non-goals in the spec |

## If this were production

| Upgrade | When | Why |
|---|---|---|
| PostgreSQL, with Testcontainers in tests | Before the first deployment | H2's locking and SQL differ from production; test against the real engine |
| OAuth2/OIDC with JWT (e.g. Keycloak) | Before exposing the API to customers | Basic auth sends the password with every request and can't expire, be revoked or add MFA |
| A required Idempotency-Key (400 when missing) | Before the first external integrator goes live | A client that forgets the header can place duplicate orders. It is optional here only because the case study's request has no such header (ADR-0007) |
| Expiry for idempotency keys | When the key table grows large | Purge keys older than a defined retry window with a scheduled job (ADR-0007) |
| Transactional outbox -> Kafka | When another system needs order events (notifications, risk, reporting) | Publish exactly what was committed, without dual writes (ADR-0006) |
| An append-only ledger of balance movements | When audit or reconciliation needs per-movement history | Balances become projections of an immutable journal |
| Exchange integration | When orders reach a real venue | Execution reports drive matching, including partial fills and the fill price; a resent report is recognised by its execution id (ADR-0004, ADR-0006) |
| Manual fill booking with four-eyes approval, replacing the admin match endpoint | With the exchange integration | Fills normally arrive as execution reports. Manual booking stays for phone orders, outages and reconciliation: it takes the quantity, price and the exchange's trade reference, needs a second person's approval and an operations role, and corrects mistakes with new entries, never edits (ADR-0004) |
| A conditional UPDATE, or a single writer per account | When per-account throughput grows | Less lock contention than row locks (ADR-0003) |
| Metrics, tracing, correlation ids, an access audit log, rate limiting | Before go-live | Operability and security; turn off the Swagger UI too |
| Traceability from test results: rule ids as JUnit `@Tag`s, results uploaded from CI to the test management tool (e.g. Jira with Xray), and mutation testing with PIT | When audits ask for test evidence per requirement | `SpecTraceabilityTest` proves that a test names each rule. An audit needs proof that the rule's tests passed in a given build, and PIT shows that those tests fail when the code is wrong |
