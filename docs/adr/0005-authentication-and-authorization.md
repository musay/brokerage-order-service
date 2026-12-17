# ADR-0005: Authentication and authorization

Status: Accepted

Date: 2026-12-16

## Context
- Every endpoint needs HTTP Basic authentication.
- The admin can see every customer.
- Customers can log in and act on their own records only.
- The main risk is object-level authorization: BOLA or IDOR. Order ids are
  sequential, so an attacker could walk through them to probe for other customers' orders.

## Decision
- **Stateless HTTP Basic with BCrypt.** There are no sessions or cookies, so CSRF protection is turned
  off: with no cookie, there's nothing for a cross-site request to borrow.
- **Where credentials live:**
  - The admin credential comes from configuration (`APP_ADMIN_USERNAME` / `APP_ADMIN_PASSWORD`) and is
    hashed at startup.
  - Customer credentials are stored in the `customer` table as BCrypt hashes.
- **Resources are nested under their owner:** `/api/v1/customers/{customerId}/...`. A single rule in
  `SecurityConfig` covers all of them: allow the admin, or the customer whose id equals
  `{customerId}`.
  - `/api/v1/admin/**` requires `ROLE_ADMIN`.
  - Health and the API docs are public.
  - Everything else is denied by default.
- **Orders are always looked up by `(orderId, customerId)`.** Asking for another customer's order
  returns `404`, not `403`, so ids can't be probed.
- **401 and 403 responses are Problem Details,** in the same format as every other error.

## Consequences
- **Gains:**
  - All access rules sit in one place and fail closed.
  - Any new endpoint under `/customers/{id}` is protected automatically.
  - Ownership is enforced twice: by the path rule and by the scoped query.
- **Costs:**
  - Basic auth sends credentials with every request, so TLS is mandatory outside local use.
  - BCrypt runs on every request (a few milliseconds).
  - Credentials can't expire or be revoked mid-session.

## Alternatives considered
- **`@PreAuthorize` on each endpoint.** Rejected: it's easy to forget on a new method, and the rules
  end up scattered.
- **Flat `/orders?customerId=` with ownership checks in the services.** Rejected: it mixes
  authorization into business code and is harder to audit.

## Revisit when
Moving to production. That means:
- OAuth2/OIDC (for example Keycloak), with JWT bearer tokens carrying a customer-id claim;
- employees and customers as separate clients;
- finer-grained employee roles (trader, back office);
- rate limiting;
- an audit log of who accessed which customer.
