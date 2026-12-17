# Brokerage Order Service: Specification

| | |
|---|---|
| Status | Accepted; the implementation follows this document |
| Source | Case study |
| Traceability | Business rules are numbered `BR-n`. Tests cite them in `@DisplayName` and so do commits. |
| Changes | This is the living spec: it describes how the system behaves now. Changes arrive as proposals in `changes/` and are applied here in the same PR as the code |

This document turns the case study into rules that can be tested.
It settles the case study's open questions and states what "correct" means for every behavior.

## 1. Scope

Brokerage employees (the admin) submit, list and cancel stock orders. 
They also list customer holdings and confirm (matching operation) pending orders.
Customers can do the same for their own account only.
Only the admin can match orders.

Out of scope: deposits and withdrawals, customer onboarding, order modification, partial fills,
market or stop orders, fees and taxes, market data, notifications and events, multiple currencies etc.

## 2. Domain

| Entity | Fields | Notes |
|---|---|---|
| Asset | customerId, assetName, size, usableSize | One row per (customer, asset). TRY is an asset row. |
| Order | customerId, assetName, orderSide, size, price, status, createDate | `size` is in shares, `price` is TRY per share |
| OrderSide | BUY, SELL | |
| OrderStatus | PENDING, MATCHED, CANCELED | |

- **size** is what the customer owns.
- **usableSize** is the part that is free to commit to new orders.
- **size − usableSize** is what pending orders have reserved.

```mermaid
stateDiagram-v2
    [*] --> PENDING: place, reserve
    PENDING --> CANCELED: cancel
    PENDING --> MATCHED: settle
    CANCELED --> [*]
    MATCHED --> [*]
```

## 3. Business rules

**Placing orders**

- **BR-1.** A new order is `PENDING`. The server sets `createDate` in UTC; clients cannot supply it.
- **BR-2.** `assetName` is a ticker of 1–12 letters, digits or dots. It is case-insensitive and stored
  upper-case. `TRY` cannot be ordered because it is the settlement currency of every order to
  `UNSUPPORTED_ASSET`.
- **BR-3.** `size` is a positive whole number of shares. `price` is a positive TRY amount with at most
  4 decimals.
- **BR-4.** A BUY reserves `size x price` TRY by lowering TRY `usableSize` by that amount. If TRY
  `usableSize` is lower than that, the order is rejected to `INSUFFICIENT_BALANCE`.
- **BR-5.** A SELL reserves `size` shares by lowering the asset's `usableSize` by `size`. If the asset's
  `usableSize` is lower, or the customer doesn't hold the asset, the order is rejected to
  `INSUFFICIENT_BALANCE`.
- **BR-6.** A rejected order changes nothing. No order is stored and no balance changes.
- **BR-7.** Placing and canceling orders change only `usableSize`. Only matching changes `size`.

**Retrying a placement** ([CP-0001](changes/0001-idempotent-order-placement.md))

- **BR-22.** `POST /orders` accepts an optional `Idempotency-Key` header of 1–64 printable ASCII
  characters; a UUID is recommended. Anything else to `VALIDATION_FAILED`. Keys belong to the customer
  in the path, so two customers can use the same key independently. Without the header, placement
  behaves as in BR-1 to BR-7.
- **BR-23.** When a placement with a key succeeds, the key is stored together with the order and a
  fingerprint of the request: the normalized `assetName`, `orderSide`, `size` and `price`. The key and
  the order are stored in the same transaction, so either both exist or neither does.
- **BR-24.** A later request with the same key and the same fingerprint places nothing and reserves
  nothing. It returns `201` with the order the first request created, in its current state, and the
  same `Location`.
- **BR-25.** A request with a known key and a different fingerprint to `IDEMPOTENCY_KEY_REUSED`.
  Nothing changes.
- **BR-26.** Requests with the same key place at most one order, even when they arrive at the same
  time. A request that loses such a race either returns the original order (BR-24) or gets
  `CONCURRENT_UPDATE`. Retrying it then returns the original order.
- **BR-27.** A rejected request stores no key (BR-6), so a retry with the same key is evaluated again
  from scratch.

**Canceling orders**

- **BR-8.** Only `PENDING` orders can be canceled; anything else to `ORDER_NOT_PENDING`. Canceling sets
  the status to `CANCELED` and returns the whole reservation to `usableSize`. Orders are never
  physically deleted.

**Matching orders** (admin only)

- **BR-9.** Matching a BUY lowers TRY `size` by `size x price`, the amount that was already reserved.
  The bought asset's `size` and `usableSize` both rise by `size`.
- **BR-10.** Matching a SELL lowers the asset's `size` by `size`, the shares that were already reserved.
  TRY `size` and `usableSize` both rise by `size x price`.
- **BR-11.** If the customer doesn't hold the asset being credited yet, a holding is created.
- **BR-12.** A match request matches each listed order on its own, in ascending id order. An order and
  its balances change together or not at all. An order that doesn't exist (`ORDER_NOT_FOUND`), isn't
  `PENDING` (`ORDER_NOT_PENDING`) or can't be locked in time (`CONCURRENT_UPDATE`) is rejected, and
  the other orders are still matched. An unexpected error stops the request with `INTERNAL_ERROR`, and
  orders matched before it stay matched.
- **BR-28.** A match request that passes validation returns `200` with `matchedOrders` and
  `rejectedOrders`, each in ascending id order, even when every order is rejected. A rejected order
  carries its `orderId`, `code` and `detail`, and the code is one of those in BR-12.
- **BR-13.** `MATCHED` and `CANCELED` are final statuses.

**Invariant**

- **BR-14.** For every asset, `0 ≤ usableSize ≤ size` at all times, whatever the mix of concurrent
  requests.

**Queries**

- **BR-15.** Order listing returns the customer's orders with `from ≤ createDate < to`, newest first.
  Results are paged: the default page size is 20 and the maximum is 100. The optional filters
  `status`, `orderSide` and `assetName` match exactly. `from` must be before `to`; otherwise to
  `INVALID_DATE_RANGE`.
- **BR-16.** Asset listing returns all of the customer's holdings, TRY included, sorted by
  `assetName`. It can optionally be filtered by `assetName`.
- **BR-17.** Any request for a customer that doesn't exist to `CUSTOMER_NOT_FOUND`.

**Access**

- **BR-18.** Every endpoint requires HTTP Basic authentication, except health and the API docs.
- **BR-19.** The admin can act on every customer. A customer can only use endpoints under their own
  `/customers/{customerId}`; anything else to `FORBIDDEN`.
- **BR-20.** An order is found only under its owner's path. `/customers/A/orders/{id}` for an order
  that belongs to customer B to `ORDER_NOT_FOUND`, so nobody can probe which order ids exist.
- **BR-21.** Only the admin can match orders.

## 4. API contract

Base path: `/api/v1`. All amounts are JSON numbers. All timestamps are ISO-8601 UTC instants.

| Method | Path | Access | Success |
|---|---|---|---|
| POST | `/customers/{customerId}/orders`, optional `Idempotency-Key` header (BR-22) | admin, owner | `201` + `Location` |
| GET | `/customers/{customerId}/orders?from&to[&status&orderSide&assetName&page&size]` | admin, owner | `200`, a page of orders |
| GET | `/customers/{customerId}/orders/{orderId}` | admin, owner | `200` |
| DELETE | `/customers/{customerId}/orders/{orderId}` | admin, owner | `200`, the canceled order |
| GET | `/customers/{customerId}/assets[?assetName]` | admin, owner | `200` |
| POST | `/admin/orders/match`, body `{"orderIds":[…]}` (1–100 ids) | admin | `200`, the matched and the rejected orders (BR-28) |

Errors use RFC 9457 Problem Details and always carry a stable 'code':

| HTTP | code |
|---|---|
| 400 | `VALIDATION_FAILED` (includes an `errors[]` list of fields), `MALFORMED_REQUEST`, `INVALID_DATE_RANGE` |
| 401 | `UNAUTHORIZED` |
| 403 | `FORBIDDEN` |
| 404 | `CUSTOMER_NOT_FOUND`, `ORDER_NOT_FOUND` |
| 409 | `ORDER_NOT_PENDING`, `CONCURRENT_UPDATE` (a lock timeout or a concurrent creation) |
| 422 | `INSUFFICIENT_BALANCE`, `UNSUPPORTED_ASSET`, `IDEMPOTENCY_KEY_REUSED` |

## 5. Acceptance criteria

| ID | Given | When | Then |
|---|---|---|---|
| AC-1 | TRY size 1,000, usable 1,000 | BUY 5 THYAO @ 100 | `201`, PENDING; TRY usable 500, size 1,000 |
| AC-2 | TRY usable 400 | BUY 5 THYAO @ 100 | `422 INSUFFICIENT_BALANCE`; no order stored; TRY usable 400 |
| AC-3 | THYAO size 10, usable 10 | SELL 4 THYAO @ 120 | `201`; THYAO usable 6, size 10 |
| AC-4 | no GARAN holding | SELL 1 GARAN @ 50 | `422 INSUFFICIENT_BALANCE` |
| AC-5 | any customer | an order for `TRY` | `422 UNSUPPORTED_ASSET` |
| AC-6 | any customer | size `1.5`, or price `0`, or price `1.23456` | `400 VALIDATION_FAILED` naming the field |
| AC-7 | PENDING BUY 5 @ 100; TRY usable 500 | cancel it | `200` CANCELED; TRY usable 1,000 |
| AC-8 | a MATCHED or CANCELED order | cancel it | `409 ORDER_NOT_PENDING`; balances unchanged |
| AC-9 | PENDING BUY 5 THYAO @ 100; TRY 1,000 / usable 500; no THYAO | admin matches it | MATCHED; TRY 500 / 500; THYAO 5 / 5 |
| AC-10 | PENDING SELL 4 THYAO @ 120; THYAO 10 / usable 6; TRY 0 / 0 | admin matches it | MATCHED; THYAO 6 / 6; TRY 480 / 480 |
| AC-11 | orders P (PENDING) and M (MATCHED) | admin matches [P, M] | `200`; P is MATCHED and its balances settle; M is rejected with `ORDER_NOT_PENDING` and its balances don't change |
| AC-12 | TRY usable 1,000 | 20 concurrent BUYs of 100 TRY each | exactly 10 succeed and 10 get `INSUFFICIENT_BALANCE`; TRY usable 0, never negative |
| AC-13 | orders created at 10:00, 11:00, 12:00 | list with from 10:00, to 12:00 | the 11:00 and 10:00 orders, in that order |
| AC-14 | no credentials, or a wrong password | any `/api` call | `401` with `WWW-Authenticate: Basic` |
| AC-15 | customer Alice is authenticated | `GET /customers/{bob}/assets` | `403 FORBIDDEN` |
| AC-16 | order 42 belongs to Bob | admin calls `GET /customers/{alice}/orders/42` | `404 ORDER_NOT_FOUND` |
| AC-17 | customer Alice is authenticated | `POST /admin/orders/match` | `403 FORBIDDEN` |
| AC-18 | TRY usable 1,000 | BUY 5 THYAO @ 100 with key K, sent twice | both `201` with the same order id; one order stored; TRY usable 500 |
| AC-19 | an order placed with key K | BUY 6 THYAO @ 100 with key K | `422 IDEMPOTENCY_KEY_REUSED`; no new order; balances unchanged |
| AC-20 | TRY usable 1,000 | 10 identical BUYs of 100 TRY with key K, at the same time | one order stored, and every request returns it; TRY usable 900 |
| AC-21 | Alice placed an order with key K | an order for Bob with key K | `201`, a new order for Bob |
| AC-22 | TRY 1,000, with 700 reserved by a pending order | BUY 5 THYAO @ 100 with key K; cancel the pending order; retry with key K | `422 INSUFFICIENT_BALANCE`, then `201` |
| AC-23 | any customer | a key longer than 64 characters, or one containing a space | `400 VALIDATION_FAILED` naming `Idempotency-Key` |
| AC-24 | PENDING order P; no order 999 | admin matches [P, 999] | `200`; P is MATCHED; 999 is rejected with `ORDER_NOT_FOUND` |
| AC-25 | orders P1 and P2 matched by an earlier request | the same request is sent again | `200`; no matched orders; P1 and P2 rejected with `ORDER_NOT_PENDING`; balances unchanged |

## 6. Assumptions and interpretations

The case study leaves these points open. The ADRs give the reasoning behind the larger ones.

- **A-1. Which matching this is.** Matching is the brokerage recording an execution that the exchange
  has already made, at the order's own price. The case study matches each order on its own and updates
  only that customer's balances, so this is not internal crossing. customer orders are not paired
  against each other, there are no partial fills, and the admin chooses which orders to match. See
  [ADR-0004](adr/0004-order-matching-semantics.md).
- **A-2. Delete is a soft cancel.** The order is kept with status `CANCELED` so that there is an audit
  trail.
- **A-3. Exact arithmetic.** Shares are whole numbers and prices have at most 4 decimals, so
  `size x price` is always exact and never rounded. See
  [ADR-0002](adr/0002-money-and-reservation-model.md).
- **A-4. No market rules.** There are no fees, commissions, taxes, trading hours, price bands or
  instrument catalog.
- **A-5. Accounts are provisioned elsewhere.** Customers and their starting balances are set up outside
  this service. We seeds them with demo data. There are no deposit, withdrawal or customer-management
  endpoints.
- **A-6. Identity.** Customer ids are numeric. Customer credentials are stored here as BCrypt hashes. The admin credential comes from configuration.
- **A-7. Date ranges are half-open.** They are written `[from, to)` and use ISO-8601 instants, so ranges never overlap or count an order twice.
- **A-8. Unknown customers.** A request for a customer that doesn't exist gets `404`, not an empty
  result.
- **A-9. Idempotency keys don't expire.** Keys are kept indefinitely, so there is no retry window
  after which a key could be reused for a different order. Expiry needs a defined window and a cleanup
  job. See
  [ADR-0007](adr/0007-idempotent-order-placement.md).
