# ADR-0001: Pragmatic layering instead of full hexagonal architecture

Status: Accepted

Date: 2026-12-15

## Context
The service is small: six endpoints, one database and no external systems.
The business rules (reservation, settlement, the order lifecycle) are the valuable part.
They need to be isolated and easy to test. 
Full hexagonal architecture would add inbound and outbound ports, adapters, and a persistence
model separate from the domain model, with mappers between them. That roughly doubles the number of
classes. 
Its payoff comes from swapping or adding adapters, and this service has no second adapter.

## Decision
- **Package by feature:** `order`, `asset` and `customer`, plus the shared `security` and
  `common` packages. Inside each feature: `api` -> `application` -> `domain`, and `infrastructure` for
  persistence.
- **Rules live in the domain objects:** `Order.place/cancel/match`, `Asset.reserve/release/...` and
  `OrderSide`. They don't depend on Spring, so plain unit tests cover them.
- **One model.** The domain entities carry JPA annotations; there is no separate persistence model.
- **Application services** own transactions and locking, and call the Spring Data repositories
  directly.
- **Controllers** only translate between HTTP and commands or DTOs.
- **Dependencies point inward,** and `asset` never depends on `order`. `ArchitectureTest` (ArchUnit)
  enforces both, so a violation fails the build.

## Consequences
- **Gains:**
  - The codebase is small and easy to navigate.
  - Each feature can be read top to bottom in one package.
  - Domain tests run in milliseconds.
  - Prevent anemic model design which is an antipattern.
- **Costs:**
  - JPA annotations sit in the domain classes, so a persistence change can touch them.
  - There are no repository ports, so a second persistence technology would need refactoring.

## Alternatives considered
- **Full hexagonal (ports and adapters).** Not yet: there's nothing to swap. The essential parts are
  kept: rules isolated in the domain, dependencies pointing inward, and boundaries checked by tests.
- **Package by layer** (`controllers/`, `services/`, `repositories/`). Rejected: it scatters each
  feature across the tree and hides feature boundaries.
- **Separate order and asset services.** Rejected: placing an order must update the order and the
  balance atomically. Splitting them would need a saga to solve a problem the service doesn't have.

## Revisit when
- **An exchange connection arrives.** Add an `ExecutionVenue` port at the matching
  boundary, so that execution reports drive matching.
- **Other systems need order events.** Add an `OrderEventPublisher` port backed by a transactional
  outbox.
- **The persistence model diverges from the domain,** for example a ledger of balance movements. Split
  the persistence entities out at that point.
