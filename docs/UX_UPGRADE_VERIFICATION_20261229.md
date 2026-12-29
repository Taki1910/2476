# UX Upgrade Verification & REQ-UX-003 Closure

Date: 2026-12-29. Requirement: `REQ-UX-003`. Status: **COMPLETED**.
Branch: `verify/req-ux-003` (from `main` `ad8cbea`, fast-forward merged into `main`).

This report closes the seven-slice shopping and staff UX upgrade (`UX01`–`UX07`) with fresh real-browser verification on both the isolated `/test-browser/ux05/` fixture harness and a fresh disposable V1–V61 SQL Server demo stack (`SPRING_PROFILES_ACTIVE=demo`, UTC, `127.0.0.1:8081` + Vite `127.0.0.1:5173`). It also records Wave 5 Notifications UI and canonical WebP asset verification. Historical baseline [FINAL_FREEZE.md](FINAL_FREEZE.md) (V1–V33) remains immutable.

## Verified Evidence Matrix

| Gate | Scope & Measurements | Result |
| --- | --- | --- |
| Phase A — UX05 isolated harness (`/test-browser/ux05/`) | Desktop `1440×900` (`html=body=1425px`) and Mobile `390×844` (`html=body=375px`): `DELIVERY` (`Ready for dispatch`) and `PICKUP` (`Ready for pickup`) 4-timestamp timelines (`Created`, `Paid`, `Accepted`, `Ready`), `headerRect.bottom < mainHeadingRect.top` at `scrollY=0` (gaps `198.59px` desktop, `165.0px` mobile — no sticky-header clipping/occlusion), delayed `A → B` late-response race (`bStillVisibleAfterRelease: true`, `aLeakedAfterRelease: false`), `403` + keyboard `Tab`/`Enter` retry recovery, and `404` clearing stale details/actions. Expected harness CSP block only for Vite HMR websocket; 0 app console errors. | **PASS** |
| WebP & Assets (Storefront, PDP, Storefront Mgmt) | Home/Catalog hero + 18 product cards all `-640.webp` (`200`/`304`); PDP main images `court-classic-1200.webp` & `lite-runner-1200.webp` / `lite-runner-details-1200.webp` (`200`); Storefront Management 18 candidate thumbnails + 8 media options `-640.webp`, 1 editorial `.jpg`, preview `-1200.webp`. **0 raw `.png`, 0 image 404s, 0 app console errors.** | **PASS** |
| UX01 — Product Comparison | 3-product selection, differences-only toggle (`9 -> 8` rows), `Escape` close & focus return to `Open comparison (3)` when focus inside panel, reopen network revalidation (`GET /api/v1/storefront/products/... 200`), mobile `390×844` 2-column pairing with `0` overflow. Two minor mobile CSS polish fixes applied and re-verified (`97156bf`, `e516838`). | **PASS** |
| UX02 & UX03 — PDP & Fit Assistant | Multi-image gallery switching (`Lite Runner`, `-1200.webp`); `390×844` mobile sticky purchase bar hidden when size selection in view (`1` button) and visible above footer when scrolled (`2` buttons, no overlap); quick-size `Find my size` (`EU 40`, `About right`) advisory only with `aria-pressed="false"`, disabled add button, empty cart. | **PASS** |
| UX04, UX05 & Wave 5 Notifications (`customer.demo`) | Cart pickup/delivery toggle, server quote (`1,490,000 ₫ - 149,000 ₫ = 1,341,000 ₫`), live demo PICKUP order `SC-18475A93` + demo VNPAY confirmation (`PaymentResultView`), live order timelines (`SC-18475A93`, `SC-7AF98355`, `SC-434BF9C7`, `SC-A923DEF3` refunded). Notifications inbox (`/notifications`): header bell unread badge `2 -> 1` after clicking `Payment received` and navigating to the order. | **PASS** |
| UX06 — Discovery & VI/EN | `Everyday` + `White` + `2000000` synced to `/?q=daily+white+under+2000000#product-search` (`3 products`, parsed as `2,000,000 ₫`, not `2 ₫`); `under 2000000` (`15 products`); `Running` (`5 products`); VI/EN switch & clear filters restored `18 products`. | **PASS** |
| UX07 — Staff roles | `operations.demo`: `/operations/fulfillments` (`10 shown · 16 normal tasks`, `3` missing fulfillment recovery rows) and `/operations/inventory/transfers` (`73` SKU rows, status filters & counts, tables scroll inside wrappers). `cashier.demo`: `/operations/pos` shift gate clean (read-only). `manager.demo`: `/operations/reports` (`Net sales 7,601,000 ₫`, `REVIEW_REQUIRED` expandable details) and `/operations/storefront` (all WebP thumbnails). All roles `0` overflow at `390×844` & `1440×900`, `0` console errors, `0` unexpected 4xx/5xx. | **PASS** |
| Responsive Matrix & Zoom | `scrollWidth <= clientWidth` across `320px`, `390px`, `768px`, and `1440px` on Catalog, PDP, Cart, and Order Detail (`0` overflowing elements). 200% zoom CSS viewport equivalents (`720×450`, `640×450`) had `0` clipped buttons/links and `0` horizontal overflow. | **PASS** |

## Minor Tooling Limitations & Non-Blocking Observations

- `prefers-reduced-motion: reduce` runtime emulation and direct `img.complete`/`img.naturalWidth` DOM evaluation are not exposed by the `webview_browser` sandbox facade; images were verified via HTTP status, non-zero bounding boxes, and visual screenshots.
- When focus sits on a catalog card outside the comparison drawer after auto-open, `Escape` does not close the drawer (pressing `Escape` inside the drawer closes it and returns focus).
- Transient `ERR_ABORTED` entries appeared only on in-flight background requests during fast route or sign-out/sign-in transitions; settled states showed `0` console errors.

## Fixes Applied & Re-Verified

1. **`97156bf`** — `frontend/src/styles/catalog.css`, `frontend/src/styles/responsive.css`: Prevented mid-word breaking (`compariso / n`) on `Remove from comparison` in the mobile `390×844` 2-column comparison table header (`overflow-wrap: normal; word-break: normal;`, narrower `5.5rem` feature column on `<=768px`).
2. **`e516838`** — `frontend/src/styles/catalog.css`: Added `display: block; white-space: nowrap; overflow-wrap: normal;` to `.comparison-table .price-original` and spacing above `.product-promo-pill` so strikethrough promo prices (e.g. `1,490,000 ₫`) stay on a single unbroken line on `390×844` mobile.

Post-fix automated gate:
- `vue-tsc -b` PASS
- Vitest: **40/40 files, 504/504 PASS**
- `vite build`: PASS (exit 0)

## Durable Screenshot Artifacts (gitignored)

- `artifacts/ux-003-20261229/ux05-harness-mobile-delivery.png` (`390×844` UX05 harness prepared DELIVERY)
- `artifacts/ux-003-20261229/notifications-desktop-1440.png` (`1440×900` Wave 5 Notifications inbox)
- `artifacts/ux-003-20261229/storefront-mgmt-desktop-1440.png` (`1440×900` Storefront Management)
- `artifacts/ux-003-20261229/comparison-mobile-390-fixed.png` (`390×844` button wrap fix)
- `artifacts/ux-003-20261229/comparison-mobile-390-verified.png` (`390×844` final button + price-row fix)

Disposable database `shoe_commerce_ux003_demo_20261229` and temporary SQL login `ux003_demo_20261229` were dropped after verification. `frontend/test-browser/ux05/` remains preserved untouched.
