# ADR-0051 — Transactional in-app notifications

2026-12-13 · ACCEPTED · REQ-NOT-001 Wave 5

## Decision

Authenticated customers receive mandatory notices for new online orders, payment,
pickup readiness, dispatch, completion, cancellation, returns, exchanges and
confirmed refunds. Marketing preferences cannot suppress these notices. No
historical backfill, POS broadcasts, external delivery, or marketing subscriptions.
Use versioned event keys for localized presentation. Store no recipient address,
payment credentials, free text or client-supplied links.

Write the delivery intent from the order owner inside the transition transaction.
Deduplicate by order, event, source and channel. A committed outbox row becomes
an inbox item when the in-app adapter marks it SENT. Claim via conditional SQL,
recover abandoned claims and fence stale completions by token. Delivery failure
retries independently of financial transactions. Future external adapters require
separate admission, consent rules and provider idempotency.

## Contract and acceptance

GET /api/v1/notifications?page=0&size=20 returns newest-first items, page, size,
hasNext and unreadCount. GET /api/v1/notifications/unread-count returns unreadCount.
POST /api/v1/notifications/{id}/read requires CSRF, marks only that customer's
notification read once, and returns unreadCount. Use ORDER_PLACE permission,
no-store and the same 404 for absent or foreign IDs. No client selects a recipient.

Verify transaction rollback, concurrent dedupe, lease recovery, bounded retries,
account isolation, pagination and read replay. Check the bell and order links on
mobile and desktop, Vietnamese and English, including switching accounts.
