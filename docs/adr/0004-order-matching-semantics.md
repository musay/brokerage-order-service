# ADR-0004: Order matching semantics

Status: Accepted

Date: 2026-12-16

## Context
An admin-only endpoint that "matches a set of pending orders". Each order becomes `MATCHED` and its balances are updated.

At a brokerage, matching can mean two things: pairing customers' BUY and SELL orders inside the broker
(internal crossing), or recording an execution that an exchange's matching engine has already made. 
Its wording points to the second: each order becomes `MATCHED` on its own and only "the corresponding
asset balances", those of that order's customer, change.

## Decision
- **Meaning.** Matching means the brokerage confirms that an order was executed on the exchange at the
  order's own price. Each order settles against the customer's TRY on its own.
- **Endpoint.** `POST /api/v1/admin/orders/match` with `{"orderIds": [...]}`, taking 1–100 ids.
  Duplicate ids are ignored.
- **Each order in its own transaction,** in ascending id order (BR-12). The transaction locks the order,
  then the customer's TRY and the traded holding by asset name, which keeps the ADR-0003 lock order.
- **Expected failures reject only that order.** A missing order, a non-`PENDING` order or a lock
  timeout rolls back that order and is listed in `rejectedOrders` with its code. The other orders are
  still matched.
- **An unexpected failure stops the request** with `500 INTERNAL_ERROR`, and orders already committed
  stay matched. Carrying on would keep booking fills on a system in an unknown state.
- **A valid request always gets `200`** with `matchedOrders` and `rejectedOrders`, even when nothing was
  matched (BR-28), so the same request always gets the same response shape.

## Consequences
- **Gains:**
  - Matching mirrors how a broker books exchange fills: one execution settles one order.
  - One bad id doesn't hold up the others.
  - A transaction locks at most three rows (the order and two holdings), so customers who place or
    cancel orders rarely wait on a match request.
  - Resending a request is safe: orders matched the first time come back rejected with
    `ORDER_NOT_PENDING`, and the response says what happened to each order.
- **Costs:**
  - A request can be partly applied, so the admin has to read `rejectedOrders`. The HTTP status alone
    doesn't say whether everything was booked.
  - Up to 100 commits per request instead of one.
  - After a `500`, the response doesn't say which orders were matched before the error. The admin
    resends the request to find out.
  - There are no partial fills.
  - The execution price always equals the order price, with no price improvement.

## Alternatives considered
- **Pairing customers' BUY and SELL orders against each other (internal crossing).** Brokers do run
  internal crossing, but it needs rules the case study doesn't give: when a bid is compatible with an
  ask, which price they trade at, price-time priority, partial fills when sizes differ, and settlement
  of the counterparty's balances. The case study also has no partially filled status, and an admin
  choosing order ids doesn't fit an engine that applies fixed rules. Rejected for this scope. It would
  come as a change proposal that defines those rules.
- **A scheduled job that matches automatically.** Out of scope: there's no exchange
- **All-or-nothing in one transaction.** The first version did this: one missing or non-`PENDING`
  order failed the whole request and nothing was booked. Rejected: the admin had to find the bad id and
  resend, executions that really happened stayed unbooked in the meantime, and the request held every
  lock (up to 100 orders and their holdings) until its single commit.
- **One transaction that skips missing and non-pending orders.** Rejected: a lock timeout on one order
  would still roll back all of them, and every lock would still be held until the end.
- **One savepoint per order inside one transaction.** Rejected: rolling back to a savepoint resets the
  database connection but not the entities Hibernate has already changed in memory, so a half-applied
  order could still be written at commit. Every lock would also be held until the end.
- **`207 Multi-Status`, or `422` when every order is rejected.** Rejected: `207` comes from WebDAV and
  few JSON clients handle it, and `422` would give the same request two response shapes. `200` with a
  result per item is the common pattern.

## Revisit when
- **A real exchange connection arrives.** Matching would then be driven by execution reports carrying
  the fill quantity and price, each settling one order through the same per-order path.
- **Fills arrive in bulk from a system,** such as an end-of-day file. Import them asynchronously, book
  the valid lines, and put the rejected ones in a queue for operations to review.
- **Requests need more than 100 orders.** Accept them with `202` and a job resource the client polls.