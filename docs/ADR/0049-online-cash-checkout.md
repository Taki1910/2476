# ADR-0049 — Online cash checkout

2026-12-12 · ACCEPTED for Wave 3 by project owner.

## Confirmed

An authenticated customer can choose COD for delivery (maximum 5,000,000 VND)
or reserve for payment at pickup for 24 hours. Limit unpaid orders to two per
account. Hold stock at placement. Recognize COD revenue only when delivery and
collection are confirmed. Restore stock on refusal. Release expired pickup holds.

## Integration and acceptance

Extend cart checkout with an optional payment method. Omission preserves VNPAY
and its existing replay fingerprint. Include non-default methods in replay
identity. Check the authoritative final payable amount including shipping after
discounts. Serialize admission under the existing account lock after replay
and before reservation. Race three checkouts and verify two admissions, no
extra stock or voucher holds, and successful identical replay at capacity.

Require scoped staff authorization and atomic audited settlement. Race expiry
against pickup collection and refusal against delivery collection. Verify one
terminal outcome, one stock effect, no duplicate revenue, and no VNPAY dispatch.
Verify customer and staff screens on mobile and desktop and retain prepaid
checkout regression tests.

## Cash custody and scope

ADR-0005 (Cash) requires an active cashier shift/register for cash tender.
Use that rule for both methods. Internal COD only. The cashier verifies delivery
and actual receipt of the exact amount before recording cash at the order
location. Third-party remittance and post-settlement cash returns are deferred.
The two-order limit combines unpaid COD and PAY_AT_PICKUP only. VNPAY is excluded.
Cash belongs to the shift drawer and counts toward online channel sales once.

## Compatibility during rollout

`POST /api/v1/orders/cart-checkout` accepts optional `paymentMethod` with
`VNPAY`, `COD` or `PAY_AT_PICKUP`. Existing clients omit the field and retain
VNPAY. The order response includes the method for online orders. Compare the
stored method separately from the unchanged checkout fingerprint on both replay
paths. Reusing an owner/key with another method yields `IDEMPOTENCY_KEY_CONFLICT`.
The browser restores the original method with the original key after timeout.
Never silently substitute VNPAY. Apply migrations through V57 before enabling
new clients. Do not roll back to a server unaware of cash orders while any are
outstanding. Preserve immutable tenders, reservation and audit history.

## Staff commands

- POST /api/v1/fulfillments/{id}/collect-cash takes shiftId and the exact VND
  amount. Require POS_SELL, location access, the cashier's own open shift and
  matching branch/register location. Replay returns the existing result even
  after close if receipt, actor and key match.
- POST /api/v1/fulfillments/{id}/refuse-cod requires scoped FULFILL_ORDER
  and a dispatched, unpaid COD order. Confirm goods returned to the location.
- Both commands require Idempotency-Key. Lock the order before fulfillment,
  then the shift when collecting, promotion usage, reservations and balances.
  Roll back on mismatch or failure. The unique tender per order fences repeats.
