# CP-0001: Idempotent order placement

Status: Implemented

Date: 2026-12-16

Author: musa

## Why
A client can't tell whether a request that timed out was processed. If the server committed the order
and the response was lost, retrying `POST /orders` places a second order and reserves the money twice.
A double-clicked Submit in an admin tool has the same effect. In a brokerage, that is a duplicate
trade. The README lists this as a known limitation.

Canceling and matching don't have this problem: repeating them can't apply twice, because the second
attempt finds the order no longer `PENDING`.

## Spec changes

**Added**
- **BR-22.** `POST /orders` accepts an optional `Idempotency-Key` header of 1–64 printable ASCII
  characters; a UUID is recommended. Anything else -> `VALIDATION_FAILED`. Keys belong to the customer
  in the path, so two customers can use the same key independently. Without the header, placement
  behaves as before (BR-1 to BR-7).
- **BR-23.** When a placement with a key succeeds, the key is stored together with the order and a
  fingerprint of the request: the normalized `assetName`, `orderSide`, `size` and `price`. The key and
  the order are stored in the same transaction, so either both exist or neither does.
- **BR-24.** A later request with the same key and the same fingerprint places nothing and reserves
  nothing. It returns `201` with the order the first request created, in its current state, and the
  same `Location`.
- **BR-25.** A request with a known key and a different fingerprint -> `IDEMPOTENCY_KEY_REUSED`.
  Nothing changes.
- **BR-26.** Requests with the same key place at most one order, even when they arrive at the same
  time. A request that loses such a race either returns the original order (BR-24) or gets
  `CONCURRENT_UPDATE`. Retrying it then returns the original order.
- **BR-27.** A rejected request stores no key (BR-6), so a retry with the same key is evaluated again
  from scratch.
- **A-9.** Keys are kept indefinitely in this version.

**Acceptance criteria**

| ID | Given | When | Then |
|---|---|---|---|
| AC-18 | TRY usable 1,000 | BUY 5 THYAO @ 100 with key K, sent twice | both `201` with the same order id; one order stored; TRY usable 500 |
| AC-19 | an order placed with key K | BUY 6 THYAO @ 100 with key K | `422 IDEMPOTENCY_KEY_REUSED`; no new order; balances unchanged |
| AC-20 | TRY usable 1,000 | 10 identical BUYs of 100 TRY with key K, at the same time | one order stored, and every request returns it; TRY usable 900 |
| AC-21 | Alice placed an order with key K | an order for Bob with key K | `201`, a new order for Bob |
| AC-22 | TRY 1,000, with 700 reserved by a pending order | BUY 5 THYAO @ 100 with key K; cancel the pending order; retry with key K | `INSUFFICIENT_BALANCE`, then `201` |
| AC-23 | any customer | a key longer than 64 characters, or one containing a space | `400` naming `Idempotency-Key` |

## Contract and data impact
- **API:** a new optional request header on `POST /orders`, a new error code
  `IDEMPOTENCY_KEY_REUSED`, and `409 CONCURRENT_UPDATE`becomes possible on
  this endpoint. Clients that don't send the header see no change.
- **Data:** a new table for keys, added by a Flyway migration. Existing tables don't change.

## Out of scope
- **Keys on other endpoints.** Cancel and match can't apply twice already (see Why).
- **Key expiry.** Purging old keys needs a scheduled job and a retry window defined in the spec.
- **Replaying the exact first response.** A retry returns the order as it is now, which may no longer
  be `PENDING`.
- **Making the header required.** The case study defines the create-order request without it, so a
  client following the brief would get `400` on every placement. It should become required before
  the first external integrator goes live (ADR-0007).

## Decisions
- Where keys are stored, how requests are compared, and how racing requests are handled:
  [ADR-0007](../adr/0007-idempotent-order-placement.md).

## Done when
- [x] The spec changes above are applied to `docs/spec.md` in the same PR as the code
- [x] Tests cite the new and changed ids in `@DisplayName`
- [x] ADRs are added or updated for the decisions above
- [x] `./mvnw verify` is green
- [x] Status is set to `Implemented`
