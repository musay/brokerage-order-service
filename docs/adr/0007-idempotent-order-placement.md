# ADR-0007: Idempotent order placement

Status: Accepted

Date: 2026-12-16

## Context
[CP-0001](../changes/0001-idempotent-order-placement.md) adds an optional `Idempotency-Key` header to
`POST /orders`, so a retried request can't place and fund a second order.

One guarantee: at most one order per key, with the money reserved
once even if the service crashes between steps.

## Decision
- **Store keys in the same database, in the same transaction as the order.** A separate
  `idempotency_record` table holds the customer id, the key, a request fingerprint and the order id.
  A unique constraint on (customer id, key) is the final guarantee.
- **Compare requests by a fingerprint of the normalized fields.** The fingerprint is a SHA-256 hash of
  the normalized `assetName`, `orderSide`, `size` and `price`, not of the raw body bytes. So
  formatting differences (field order, whitespace, `thyao` versus `THYAO`, `10` versus `10.0`) count
  as the same request.
- **Lock the funding holding first, then look the key up.** Identical requests lock the same holding
  (TRY for a BUY, the shares for a SELL), so the database serializes them. By the time a later request
  holds the lock, the first one has committed, and the later one finds its key and returns the
  original order. Requests that share a key but have different bodies may lock different holdings.
  For those, the unique constraint decides: the loser rolls back completely and gets the retryable
  `409 CONCURRENT_UPDATE`.
- **Insert the key last.** The key is the transaction's last write, after the order.
- **Replays return the order, not a stored copy of the response.** The response is rebuilt from the
  order as it is now, which may be `MATCHED` or `CANCELED` by then.
- **Remember successes only.** A rejected placement changes nothing, so storing its key would
  only stop a legitimate retry.
- **Keys don't expire**

## Consequences
- **Gains:**
  - A client can retry a placement safely as long as it sends the key, without any coordination.
  - The guarantee comes from the database alone. No second store has to stay consistent with it.
  - Clients that don't send the header see no change.
- **Costs:**
  - A keyed placement does one extra lookup and one extra insert.
  - A replay takes the same funding lock as a new placement.
  - A replay can't reproduce the exact first response, only the order's current state.
  - The key table grows without bound until expiry is added.
  - A client that doesn't send the header isn't protected, and its retry can place a second order.

## Alternatives considered
- **Key columns on `orders`, or a client order id.**  It was rejected for now because it mixes an HTTP
  retry concern into the `Order` aggregate, and old keys couldn't be purged without touching orders.
  Worth revisiting when clients need to refer to orders by their own id.
- **A cache such as Redis, with a time-to-live.** Rejected: it can't commit in the same transaction as
  the order. A crash between the two writes would break the guarantee.
- **Storing the full first response and replaying it.** This gives an exact replay, error responses
  included. It was rejected because it means more storage, and the replayed state goes stale.
- **Looking the key up before taking the lock.** Rejected: identical requests arriving together would
  all miss the key, and all but one would get 409 instead of the original order.
- **A required header.** Rejected for this version. To make it easy to test. Production should require it.

## Revisit when
- **The key table grows large.** Purge keys older than a retry window, such as 24 hours, with a
  scheduled job, and define the window in the spec.
- **Another endpoint,** such as deposits or withdrawals. Generalize
  the record to (customer, endpoint, key).
