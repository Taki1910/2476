# Current State

Historical entries from October through 2026-12-13 (180 KB) are preserved verbatim in [archive/CURRENT_STATE_2026_ARCHIVE.md](archive/CURRENT_STATE_2026_ARCHIVE.md).

## Project position (2026-12-29)

- **Branch:** `verify/req-ux-003` (fast-forward merged into `main` and pushed to `origin/main` to trigger GitHub Actions CI).
- **Schema:** SQL Server, Flyway **V1–V61** continuous.
- **Historical certified snapshot:** [docs/FINAL_FREEZE.md](../docs/FINAL_FREEZE.md) (V1–V33, HEAD `2302354`). Remains immutable historical evidence.
- **Current verified baseline:** [docs/CURRENT_BASELINE.md](../docs/CURRENT_BASELINE.md) (V1–V61, 2026-12-29).

## Latest completed task — REQ-UX-003 Browser Acceptance Closure (2026-12-29)

- **Report:** [docs/UX_UPGRADE_VERIFICATION_20261229.md](../docs/UX_UPGRADE_VERIFICATION_20261229.md); screenshots archived under gitignored `artifacts/ux-003-20261229/`.
- **Phase A (`/test-browser/ux05/` harness):** PASS at `1440×900` and `390×844` — prepared `DELIVERY`/`PICKUP` 4-timestamp timelines, zero sticky-header occlusion (`198.59px` desktop / `165.0px` mobile gap), delayed `A→B` race safety, `403` + `Tab`/`Enter` keyboard retry recovery, `404` cleanup.
- **Phase B (live V1–V61 demo stack, customer flows & Wave 5 Notifications):** PASS — 100% WebP (`-640.webp` / `-1200.webp`, 0 PNGs, 0 image 404s), `UX01`–`UX06`, `320/390/768/1440px` responsive matrix + `200%` zoom CSS equivalents (0 overflow), demo PICKUP order `SC-18475A93` + VNPAY demo confirmation + Notifications inbox unread badge `2 -> 1`.
- **Phase C (`UX07` staff roles):** PASS across `operations.demo` (`/operations/fulfillments`, `/operations/inventory/transfers`), `cashier.demo` (`/operations/pos`), and `manager.demo` (`/operations/reports`, `/operations/storefront` all WebP thumbnails).
- **Mobile CSS fixes (`97156bf`, `e516838`):** Fixed `Remove from comparison` mid-word wrap and kept strikethrough `.price-original` on one unbroken line on `390×844` mobile; both re-verified in browser + `vue-tsc -b` + Vitest **40/40 files, 504/504 PASS** + `vite build` exit 0.
- Disposable DB `shoe_commerce_ux003_demo_20261229` and temporary SQL login dropped cleanly (`Remaining DB=0 Login=0`). `frontend/test-browser/ux05/` preserved untouched.

## Previously completed — P2 Technical Debt Remediation & Asset Optimization (2026-12-29)

- **WebP product assets (`ee15007`):** Removed 16 raw product PNGs (~29.37 MB); `frontend/public/` reduced from **31.29 MB (58 files)** to **1.92 MB (42 files)**. `product-media.ts` serves `-640.webp`/`-1200.webp` canonically with legacy `.png` fallback; `DemoDataBootstrap` and `StorefrontMerchandisingService` updated to `-1200.webp`.
- **Platform decoupling, deprecated API retirement & validation (`d8b1be8`, `c1ca72b`):**
  - Added `ApiProblemException` in `platform.api`; **0** `platform -> domain` imports remain in `ApiExceptionHandler`.
  - Extracted `DemoPaymentService` from `DemoPaymentController`; **0** controller -> `Repository` imports remain.
  - Fixed `HV000271` container-element validation warnings in `StorefrontController` and `CustomerOrderController`.
  - Retired 3 `@Deprecated` v1 endpoints (`POST /api/v1/storefront/price-quotes`, `POST /api/v1/orders/checkout`, `PUT /api/v1/inventory/variants/{variantId}/locations/{locationId}`) and deleted `LegacyApiDeprecation.java`. Kept `PermissionCode.FULFILL_PICKUP`.
  - Updated `VerticalSlice3CheckoutExternalIT:458` (`c1ca72b`) to expect `405` for retired `POST /api/v1/orders/checkout` (because `GET /api/v1/orders/{orderId}` matches `/checkout`).
- **`ReturnRequestService` decomposition (`dfd957c`):** Decomposed into a pure acyclic DAG (`ReturnCommandSupport`, `ReturnQueryService`, `ReturnExchangeService`, slimmed `ReturnRequestService`) with unchanged `@Transactional` boundaries and lock ordering.
- **Modular test & CSS splits (`2915beb`):**
  - Split `VnPayPaymentExternalIT` into `VnPayExternalITSupport` + 4 suites (`VnPayPaymentExternalIT`, `VnPayOnlineCashExternalIT`, `VnPayReturnAndExchangeExternalIT`, `VnPayVoidAndReversalExternalIT`).
  - Split `frontend/src/cart-flow.test.ts` into `frontend/src/test-helpers/cart-flow-harness.ts` + 5 domain suites (`cart-checkout.test.ts`, `order-return-flow.test.ts`, `operations-flow.test.ts`, `product-fit-flow.test.ts`, `storefront-ux-flow.test.ts`). Updated `review-fixes.test.ts` (`@import` inlining) and `product-fit-flow.test.ts` (`-1200.webp`).
  - Split `frontend/src/styles.css` into 5-line `@import` manifest + 5 UTF-8 no-BOM modules (`base.css`, `catalog.css`, `product.css`, `commerce.css`, `responsive.css`).

## Previously completed — P0 + P1 Technical Debt Remediation (2026-12-29)

- **Wave 5 In-App Notifications (`REQ-NOT-001`, ADR-0051, `c331805`):** All 16 transactional events wired, conditional SQL claim/lease recovery/5-retry worker, 3 `/api/v1/notifications/**` endpoints.
- **CI & build hygiene (`85e9148`):** `.github/workflows/ci.yml`, JDK 25 Mockito `byte-buddy-agent`, `-Duser.timezone=UTC` in Failsafe, zero compiler/router warnings.
- **Docs & security ledger sync (`cd0b9ce`):** `REQ-SEC-003` / `REQ-SEC-004` split; ledgers, ADRs, and API docs synced to V61; `CURRENT_STATE.md` rotated.

## Verification receipts (2026-12-29, P2)

| Gate | Result |
| --- | --- |
| Backend unit (`mvnw clean test -Xlint:deprecation,-Xlint:unchecked`) | **207/207 PASS**, 0 compiler warnings, 0 Mockito agent warnings |
| SQL Server acceptance (disposable V1–V61 DBs, `-Pacceptance -Duser.timezone=UTC`) | **156/156 PASS** across 10 IT suites (`VerticalSlice1` 4/4, `VerticalSlice2` 14/14, `DemoDataBootstrap` 3/3, `Notification` 3/3, `VerticalSlice3` 40/40 after `c1ca72b`, `VerticalSlice5` 9/9, `VnPayOnlineCash` 7/7, `VnPayPayment` 26/26, `VnPayReturnAndExchange` 27/27, `VnPayVoidAndReversal` 23/23); **0 `HV000271`**, Flyway `61/61` |
| Frontend (`vue-tsc -b`, Vitest, `vite build`) | **40/40 files, 504/504 PASS**, 0 Vue Router warnings, build exit 0 |
| Static assets (`frontend/public/`) | **42 files, 1.92 MB** (down from 58 files, 31.29 MB) |

Disposable DBs `shoe_commerce_p2_verify_20261229` and `shoe_commerce_p2_verify_vs3_20261229` and their temporary SQL logins were dropped immediately after verification.

## Preserved untouched

- `frontend-review-package/` (16 items), `frontend-review-package-compact/` (7 items), `artifacts/` (gitignored evidence), `frontend/test-browser/ux05/` (`REQ-UX-003`), `PermissionCode.FULFILL_PICKUP`, historical certificates (`docs/FINAL_FREEZE.md`, `docs/PHASE_*_CERTIFICATION.md`), and `.agent/archive/CURRENT_STATE_2026_ARCHIVE.md`.

## Open gates

- `REQ-PAY-003` (planned): live VNPAY sandbox certification (requires merchant credentials and public HTTPS IPN).
- `REQ-AI-003` (planned): optional live OpenAI provider smoke (`OPENAI_API_KEY` absent).
- `REQ-SEC-004` (planned): optional forgot-password / hashed reset-token lifecycle (awaits email/SMS channel).
- `REQ-FUL-003` / `REQ-INV-002` (in_progress): Online VNPAY returns/exchanges implemented locally; external VNPAY sandbox certification pending and online cash returns deferred.
