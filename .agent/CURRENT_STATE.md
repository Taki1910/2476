# Current State

Historical entries from October through 2026-12-13 (180 KB) are preserved verbatim in [archive/CURRENT_STATE_2026_ARCHIVE.md](archive/CURRENT_STATE_2026_ARCHIVE.md).

## Project position (2026-12-29)

- **Branch:** `codex/remediation-audit-20260913` (merged cleanly into `main` at end of P0+P1 remediation wave; not pushed to remote).
- **Schema:** SQL Server, Flyway **V1–V61** continuous.
- **Historical certified snapshot:** [docs/FINAL_FREEZE.md](../docs/FINAL_FREEZE.md) (V1–V33, HEAD `2302354`). Remains immutable historical evidence.
- **Current verified baseline:** [docs/CURRENT_BASELINE.md](../docs/CURRENT_BASELINE.md) (V1–V61, 2026-12-29).

## Latest completed task — P0 + P1 Technical Debt Remediation (2026-12-29)

- **Wave 5 In-App Notifications (`REQ-NOT-001`, ADR-0051):**
  - Wired all remaining 7 domain events (`ORDER_CONFIRMED`, `PAYMENT_RECEIVED`, `READY_FOR_PICKUP` for PICKUP only, `PICKED_UP`, `OUT_FOR_DELIVERY`, `DELIVERED`, `ORDER_CANCELLED`) inside existing transactions across `CustomerOrderService`, `VerifiedPaymentResultService`, `OnlineCashSettlementService`, `PickupFulfillmentService`, `PickupCancellationTransactionService`, and `CheckoutHoldExpiryService`.
  - Added `InAppNotificationAdapter`, `NotificationDeliveryService` (conditional SQL claim with `ROWLOCK, READPAST, UPDLOCK`, 2-minute lease recovery, stale-token fencing, exponential backoff, max 5 failures → `FAILED`, UTC `LocalDateTime` binding), `NotificationDeliveryScheduler` (disabled under `test` profile), `NotificationInboxService`, and `NotificationController` (`GET /api/v1/notifications`, `GET /api/v1/notifications/unread-count`, `POST /api/v1/notifications/{id}/read`, `no-store`, `ORDER_PLACE`, CSRF, uniform 404).
  - Added `NotificationDeliveryServiceTest`, `NotificationControllerTest`, `NotificationExternalIT`, and `frontend/src/notifications.test.ts`.
  - Commit: `c331805`.
- **CI & build hygiene:**
  - Added `.github/workflows/ci.yml` (Java 25 backend unit tests + Node 22 / pnpm 10 frontend typecheck/test/build).
  - Configured `maven-dependency-plugin:properties` + `-javaagent:${net.bytebuddy:byte-buddy-agent:jar}` on Surefire and Failsafe in `backend/pom.xml` (eliminated JDK 25 Mockito dynamic-agent warnings).
  - Added `-Duser.timezone=UTC` to Failsafe `<argLine>` so SQL integration tests run in UTC like `ShoeCommerceApplication.main`.
  - Eliminated all Java deprecation/unchecked compiler warnings (`OpenAiCompatibleStylingAssistant`, test files) and the Vue Router warning in `frontend/src/app-navigation.test.ts`. Zero new frontend dependencies added.
  - Commit: `85e9148`.
- **Security ledger alignment (`REQ-SEC-003` / `REQ-SEC-004`):**
  - Kept `REQ-SEC-003` `completed` for BCrypt hashing, `authVersion` session revocation, and no legacy plaintext compatibility.
  - Split optional forgot-password / hashed reset-token lifecycle into `REQ-SEC-004` (`planned` / future scope) per `docs/SECURITY_MODEL.md`.
- **Docs & ledger sync:**
  - Synced `docs/CURRENT_BASELINE.md`, `docs/ADR/README.md` (added ADR-0048..0051), `docs/API/COMMERCE.md`, `.agent/REQUIREMENTS.yaml`, `.agent/ACCEPTANCE_MATRIX.md`, `.agent/SESSION_BRIEF.md`, `.agent/TASKS.yaml`, and rotated this file.

## Verification receipts (2026-12-29)

| Gate | Result |
| --- | --- |
| Backend unit (`mvnw clean test -Xlint:deprecation,-Xlint:unchecked`) | **207/207 PASS**, 0 compiler warnings, 0 Mockito agent warnings |
| SQL Server acceptance (disposable V1–V61 DB, `-Pacceptance -Duser.timezone=UTC`) | **135/135 PASS** (`NotificationExternalIT` 3/3, `VerticalSlice3CheckoutExternalIT` 40/40, `VerticalSlice5ExternalIT` 9/9, `VnPayPaymentExternalIT` 83/83); Flyway `61/61` |
| Frontend (`vue-tsc -b`, Vitest, `vite build`) | **36/36 files, 504/504 PASS**, 0 Vue Router warnings, build exit 0 |

Disposable DB `shoe_commerce_wave5_verify_20261229` and temporary SQL login were dropped immediately after verification.

## Open gates (not blocking P0+P1 closure)

- `REQ-PAY-003` (planned): live VNPAY sandbox certification (requires merchant credentials and public HTTPS IPN).
- `REQ-AI-003` (planned): optional live OpenAI provider smoke (`OPENAI_API_KEY` absent).
- `REQ-UX-003` (in_progress): remaining visual/browser acceptance items (`frontend/test-browser/ux05/` retained).
- `REQ-SEC-004` (planned): optional forgot-password / hashed reset-token lifecycle (awaits email/SMS channel).
- `REQ-FUL-003` / `REQ-INV-002` (in_progress): Online VNPAY returns/exchanges implemented locally; external VNPAY sandbox certification pending and online cash returns deferred.

## Next exact action (P2 backlog, deferred)

- Decompose oversized files (`ReturnRequestService.java`, `VnPayPaymentExternalIT.java`, `cart-flow.test.ts`, `styles.css`).
- Convert large PNG assets in `frontend/public/products/` to WebP/AVIF.
- Remove deprecated v1 endpoints and `platform` → domain imports in `ApiExceptionHandler`.
- Decide whether to keep or remove non-empty local review folders `frontend-review-package/` (16 items) and `frontend-review-package-compact/` (7 items).
