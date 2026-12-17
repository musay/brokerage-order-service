# ADR-0006: Synchronous order acceptance

Status: Accepted

Date: 2026-12-16

## Context
Order APIs are often built asynchronously: the request goes onto a queue, a worker processes it later,
and the client gets `202 Accepted` and polls for the outcome.

In this service, placing an order validates it, reserves `usableSize` and stores it.
That work takes milliseconds in one database transaction. Nothing slow follows it: there's no exchange
call, no external integration and no downstream consumer.

## Decision
- **Accept synchronously.** `POST /orders` validates, reserves and stores the order in one
  transaction, then answers with the outcome. That is either `201` with the order in `PENDING`, or a
  definite error such as `422 INSUFFICIENT_BALANCE`. No queue sits in front of it.
- **`PENDING`** It means "accepted and funded, awaiting execution". Everything
  after acceptance acts on `PENDING` orders, so asynchronous execution can be added behind it later
  without changing how orders are accepted.
- **No in-process async for business work.** `@Async` and in-memory executors are not used: work
  queued in memory is lost on a crash and runs outside the request's transaction.

## Consequences
- **Gains:**
  - The client gets a definite answer. An order is never "accepted now, rejected later", so there is
    no extra status to model and no polling or callback to build.
  - The balance check and the reservation stay atomic.
  - Reads reflect writes immediately, and tests stay deterministic.
  - There's no broker to run, monitor or keep consistent with the database.
- **Costs:**
  - Each account's throughput is bounded by its row lock. A burst on one account waits on the lock,
    and a wait beyond `LOCK_TIMEOUT` returns a retryable response.
  - The request thread does the work. That's acceptable only while the work stays short and local.

## Alternatives considered
- **A queue in front of placement (`202 Accepted`, then polling or a callback).** Rejected. The
  reservation must be checked atomically with the balance. Either that check still happens before the
  response, and the queue adds nothing, or orders are accepted and rejected later. That needs a
  `REJECTED` status, client polling and customer notifications.
- **Spring `@Async` or an in-memory thread pool.** Rejected for the reasons above: lost work on a crash
  and no shared transaction.
- **Domain events through a transactional outbox and Kafka, now.** Rejected: no consumer or a secondary api call exists yet.

## Revisit when
Asynchronous processing enters at these boundaries. Each one leaves acceptance synchronous.
- **A real exchange connection.** After commit, `PENDING` orders are routed to the exchange through an
  outbox, never from inside the transaction. Execution reports arrive asynchronously and settle the
  order through the same `Order.match` rules, later extended for partial fills. Statuses
  may gain `SENT` and `PARTIALLY_FILLED`.
- **Another system needs order events** (notifications, risk, reporting, a ledger). Publish them
  through a transactional outbox to Kafka, keyed by `customerId` so events for one account stay in
  order, with idempotent consumers.
- **Time-driven work** such as day-order expiry, end-of-day reconciliation or settlement. Scheduled
  jobs take locks in the ADR-0003 order.
- **Load beyond what row locks,** such as bursts at market open. Give each account a single
  writer. The client still learns the reservation outcome before the response.
