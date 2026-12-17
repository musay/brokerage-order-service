# ADR-0002: Money, quantities and the reservation model

Status: Accepted

Date: 2026-12-15

## Context
The case study models TRY as a row in the asset table. Money arithmetic has to be exact, so floating point is out.

## Decision
- **Exact numbers.** Amounts are `BigDecimal` in Java and `NUMERIC(19,4)` in the database, and they are
  always compared with `compareTo`.
- **No rounding anywhere.** Shares are whole numbers and prices have at most 4 decimals, so
  `size x price` is exact.
- **TRY is an ordinary asset row** (`assetName = 'TRY'`). Each (customer, asset) pair has exactly one
  row, enforced by a unique constraint.
- **Reservation uses `usableSize`.** `size` is what the customer owns, `usableSize` is what is free to
  commit, and the difference is reserved by pending orders:

  | | BUY | SELL |
  |---|---|---|
  | place | TRY.usable −= sizexprice | asset.usable −= size |
  | cancel | TRY.usable += sizexprice | asset.usable += size |
  | match | TRY.size −= sizexprice; asset.size, usable += size | asset.size −= size; TRY.size, usable += sizexprice |

- **The table is implemented in one place:** `OrderSide` decides which asset and amount an order
  reserves. `Order` applies the effects through `Asset.reserve / release / consumeReserved / credit`,
  and those methods protect `0 ≤ usableSize ≤ size`.
- **The database enforces the same invariant** with `CHECK` constraints.
- **JSON output.** Amounts are written as JSON numbers with trailing zeros removed (`100`, not
  `100.0000`).

## Consequences
- **Gains:**
  - Arithmetic is exact.
  - The balance rules can be read in a single class pair.
  - The invariant holds both in code and in the database.
- **Costs:**
  - Balances are mutable rows, so individual movements leave no history. Orders are the only audit
    trail.
  - `NUMERIC(19,4)` caps the largest amount (15 integer digits).

## Alternatives considered
- **`double`.** Rejected: inexact.
- **`long` minor units (kuruş).** Workable, but harder to read when shares and prices share one table,
  with no gain here.

## Revisit when
- **Fractional shares or several currencies are added.** Add a per-instrument quantity scale and a
  currency on each asset.
