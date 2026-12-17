# ADR-0003: Concurrency control for balances

Status: Accepted

Date: 2026-12-16

## Context
Checking a balance and then reserving it is a race. 
Suppose two concurrent BUY each read TRY usable 1000 and each reserve 600.
The TRY asset is insufficient even though every individual check passed.
In the same way, a cancel and a match running against the same order could release a reservation and
also settle it.

## Decision
- **Pessimistic row locks.** `SELECT … FOR UPDATE` (Spring Data `@Lock(PESSIMISTIC_WRITE)`) is taken
  inside the same transaction that checks and changes the balance, so the check and the update happen
  under one lock.
- **One lock order everywhere:** orders before assets, orders by ascending id, and assets by
  `(customerId, assetName)`. Because every transaction acquires locks in the same order, our own
  transactions can't deadlock each other.
- **A last line of defense:** the `CHECK (usable_size >= 0 AND usable_size <= size)` constraints.
- **Bounded lock waits.** The H2 `LOCK_TIMEOUT` caps how long a request waits for a lock. A timeout maps
  to `409 CONCURRENT_UPDATE`, which is safe to retry. In a match request it rejects only the order
  that waited, with the same code (BR-12).
- **Concurrent creation of a new holding.** A row that doesn't exist yet can't be locked. If two
  matches credit the same new holding at once, the unique constraint lets one of them create it. The
  other order rolls back and is rejected with `CONCURRENT_UPDATE`; matching it again succeeds.
- **Tests prove it.** `ConcurrencyIT` checks AC-12 (parallel BUYs never overdraw) and races a cancel
  against a match on the same order.

## Consequences
- **Gains:**
  - Easy to reason about.
  - Correct with any number of application instances, because the lock lives in the database.
- **Costs:**
  - Requests that touch the same customer asset run one at a time. Contention per customer is low,
    so this is acceptable.
  - A request waiting for a lock holds a database connection.

## Alternatives considered
- **Optimistic locking (`@Version`) with retries.** Rejected: each customer's TRY row is hot. Under
  bursts, retries would add complexity and failures that clients can see. A second mechanism on top
  of row locks would only raise the question "why both?".
- **An atomic conditional update** (`UPDATE asset SET usable_size = usable_size - :x WHERE … AND
  usable_size >= :x`). This is excellent and scales best, but it moves the rule out of the domain model
  into SQL. It's the first choice if throughput becomes the concern.
- **JVM locks (`synchronized`).** Rejected: they break as soon as a second instance runs.
- **`SERIALIZABLE` isolation.** Rejected: it's heavier and needs retry handling anyway.

## Revisit when
- **Per-customer throughput** is significant, for example algorithmic trading accounts. Options then are
the conditional update, or a single writer per account (a queue partitioned by customer id, such as
Kafka keyed by `customerId`).

- **Per-customer rate limiting / bulkheads:** Stop one misbehaving or high-frequency customer from grabbing all HikariCP connections and starving everyone else.
- **Striped / append-only hot accounts**
- **Separate read/write pools (and read replicas)**
