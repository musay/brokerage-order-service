# Working agreement

Note: This file here to hold the non-negotiable engineering rules for this project.
In case of any SDD toolkit migration, this content can be put as an example to the rules file.
This content is also for people and AI agents if AI driven-developments preferred.
Put this into AGENTS.md or CLAUDE.md file.


This repository is spec-driven. Behavior is defined in a reviewed spec before it is coded. 

## Commands
- `./mvnw test`: unit and slice tests, fast.
- `./mvnw verify`: everything, including integration tests, architecture rules and the coverage gate.
  Run it before every commit.
- `./mvnw spring-boot:run`: starts on :8080 with demo data (see `README.md` for the credentials).

## Workflow
1. **Behaviour changes start with a change proposal** (see "Specs" below). Nothing is coded until it
   has been reviewed.
2. **Decisions get an ADR.** If a reasonable engineer could choose differently, copy
   `docs/adr/TEMPLATE.md` to `docs/adr/NNNN-short-name.md`. An accepted decision isn't rewritten: a
   new ADR supersedes it.
3. **Test first.** Cite the rule in the test name: `@DisplayName("BR-n: ...")`. `SpecTraceabilityTest`
   fails the build if an active rule or acceptance criterion has no test, or if a test cites an id the
   spec doesn't have (for example, one that was removed).
4. **Commit small.** Use Conventional Commits (`feat(order): ...`), cite rule ids, and keep `verify`
   green.

## Specs: one living spec, one proposal per change
- **`docs/spec.md` is the current truth.** It describes how the system behaves now, never how it will
  behave. If it disagrees with a proposal, the spec wins.
- **A change starts as a proposal.** Copy `docs/changes/TEMPLATE.md` to
  `docs/changes/NNNN-short-name.md`. Fill in why, the spec changes (rules and acceptance criteria
  added, modified or removed), the contract impact and what is out of scope. Get it reviewed before
  writing code.
- **The spec changes with the code.** Apply the proposal's changes to `docs/spec.md` in the same PR as
  the implementation, then set the proposal to `Implemented`. Proposals are kept as the record of why
  the system changed.
- **Ids are permanent.** A new rule takes the next free number. Ids are never reused or renumbered. A
  removed rule stays in the spec, struck through, with the proposal that removed it:
  `~~BR-9~~ Removed by CP-0003.`
- **When a proposal is needed:** for anything that adds, changes or removes a rule, an acceptance
  criterion or an API contract. It isn't needed for a bug fix that makes the code match the spec, a
  refactor or a docs fix.
- **Split the spec by area** (`docs/spec/orders.md`, `assets.md`, `access.md`) once it no longer reads
  in about 10 minutes.

## Architecture (`ArchitectureTest` enforces this, so violations fail the build)
- **Packages by feature:** `order`, `asset`, `customer`, plus the cross-cutting `security` and
  `common`.
- **Layers inside each feature:** `api` -> `application` -> `domain`. Only `application` may use
  `infrastructure` (the repositories).
- **Business rules live in domain objects** (`Order`, `Asset`, `OrderSide`), not in controllers or
  services. The domain must not import Spring.
- **Features depend one way:** `order` -> `asset` -> `customer`. No cycles.

## Conventions
- **Money and quantities:** use `BigDecimal` and compare with `compareTo`. Never `double`. Never round
  silently.
- **Tickers:** normalize with `Asset.normalizeName`. It uses `Locale.ROOT` because, under a Turkish
  default locale, `"i".toUpperCase()` gives "İ".
- **Errors:** throw a `DomainException` that carries an `ErrorCode`. `ApiExceptionHandler` maps it to
  RFC 9457 Problem Details. Services never build HTTP responses.
- **Locking:** a write locks rows in the global order, orders by id before assets by
  (customerId, assetName). See ADR-0003. Placement looks up an `Idempotency-Key` only after it has
  locked the funding holding, and stores the key as its last write (ADR-0007).
- **Security:** endpoints under `/api/v1/customers/{customerId}/**` get owner checks automatically.
  Any other path is denied until `SecurityConfig` has an explicit rule for it.
- **Tests:** `*Test` classes are unit or slice tests (Surefire); `*IT` classes run the full context
  (Failsafe). Integration tests create their own customers through `TestData`, so they never share
  state.
- **No Lombok.** Use records for DTOs and explicit entities.
