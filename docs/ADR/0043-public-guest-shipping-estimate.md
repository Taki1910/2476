# ADR-0043: Public Guest Shipping Estimate

- Status: `ACCEPTED` (2026-12-01)
- Proposed: 2026-10-04
- Decision class: `CONFIRMED` — public API and security boundary
- Related: ADR-0031 authoritative shipping quote; ADR-0040 address resolution

## Context

A guest can build a browser cart, but the current cart quote is not a safe
guest-estimate endpoint. `POST /api/v1/storefront/cart-quotes` is authenticated,
creates an account-owned `CartQuote`, stores promotion evidence, and is later
consumed by checkout. Its application service requires an authenticated actor.
The previous security configuration restricted the geographic reference flow
to authenticated users.

Making that endpoint public, inventing a client-side fee table, or creating a
synthetic account would weaken ownership and financial boundaries. Guest
checkout remains a separate open decision; this proposal covers estimation
only.

## Decision

Add a public, non-persistent shipping-estimate use case with a
dedicated contract. It accepts normalized cart demand plus the minimum enabled
destination codes required by the existing policy. The server reuses current
catalog price lookup, delivery-origin resolution, address validation, and
`ShippingService` rule selection.

The response contains presentation-only estimates:

- merchandise subtotal;
- estimated shipping;
- estimated total;
- calculation instant or expiry guidance.

It does not create a `CartQuote`, Order, reservation, voucher claim, promotion
usage, checkout attempt, or authenticated state. It grants no checkout right
and is never accepted as checkout evidence. After authentication, checkout must
request the existing authoritative account-owned quote and may return different
availability, promotion, shipping, and total results.

`POST /api/v1/storefront/shipping-estimates` accepts `items` with `variantId` and
`quantity`, plus `destinationProvinceCode`, `destinationDistrictCode`, and
`destinationWardCode`. The `200` body contains `currency`, `calculatedAt`,
`merchandiseAmount`, `shippingFeeAmount`, and `estimatedTotalAmount`. Prices
exclude automatic offers and vouchers. No customer identity or full street
address is needed. CSRF stays enabled and the response is `Cache-Control: no-store`.

The province list, districts for one province, and wards for one district are
public GET reads. POST is limited to 20 requests per minute per servlet peer IP
per instance. A limit response is `429 SHIPPING_ESTIMATE_RATE_LIMITED` with
`Retry-After` seconds. Installations behind a reverse proxy must restore peer IP
at a trusted ingress before the rate limit can distinguish external clients.
Application code does not consume raw client forwarding headers.

Integration coverage must prove stable failure responses, the rate limit, no
durable quote/order/inventory/voucher effect, and fresh authenticated checkout
pricing through its existing quote authority.

## Rejected shortcuts

- Publishing the existing account-owned cart-quote endpoint.
- Duplicating shipping rules or totals in Vue.
- Persisting anonymous quotes under a shared/synthetic account.
- Treating a guest estimate as locked price, stock, promotion, or checkout
  authority.
