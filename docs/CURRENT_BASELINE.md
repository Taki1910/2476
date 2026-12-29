# Current baseline

## Working checkout verified on 2026-12-29

- Branch `verify/req-ux-003` (fast-forward merged into `main` and pushed to `origin/main` after `REQ-UX-003` browser acceptance closure).
- SQL Server Flyway migrations run continuously from **V1 through V61**:
  - V34–V36: inventory receiving, manual VNPAY QueryDr reconciliation, and multi-line inventory transfers.
  - V37–V39: storefront media, operations read indexes, and void provider-outcome persistence.
  - V40–V53: Online VNPAY post-fulfillment returns, partial refunds, size exchanges, detached signed reversal evidence, and multi-attempt conflict resolution (`ADR-0048`).
  - V54–V57: Online COD and pay-at-pickup checkout, holds, expiry, cash collection, refusal, and reporting attribution (`ADR-0049`).
  - V58–V60: Vietnam two-level 34-province addresses, configurable delivery estimates, and branch sales-floor availability (`ADR-0050`).
  - V61: Wave 5 transactional in-app notifications outbox/inbox, delivery worker, and customer inbox API (`ADR-0051`).
- P2 remediation & optimization (`ee15007`, `d8b1be8`, `dfd957c`, `2915beb`, `c1ca72b`):
  - Removed 16 raw product PNGs and served `-640.webp`/`-1200.webp` canonically with legacy `.png` fallback (`frontend/public/`: **31.29 MB / 58 files -> 1.92 MB / 42 files**).
  - Decoupled `platform` from domain exceptions via `ApiProblemException` (**0** `platform -> domain` imports), extracted `DemoPaymentService` (**0** controller -> `Repository` imports), fixed `HV000271`, and retired 3 `@Deprecated` v1 routes (retaining `PermissionCode.FULFILL_PICKUP`).
  - Decomposed `ReturnRequestService` into an acyclic DAG (`ReturnCommandSupport`, `ReturnQueryService`, `ReturnExchangeService`).
  - Split `VnPayPaymentExternalIT` (base + 4 suites), `cart-flow.test.ts` (harness + 5 suites), and `styles.css` (manifest + 5 CSS modules).
- Verification receipts (2026-12-29):
  - Backend unit: `mvnw clean test` — **207/207 PASS**, 0 compiler deprecation/unchecked warnings, 0 Mockito JDK 25 dynamic-agent warnings.
  - Backend SQL Server acceptance (fresh disposable V1–V61 DBs, `-Pacceptance -Duser.timezone=UTC`): **156/156 PASS** across 10 IT suites — `VerticalSlice1ExternalIT` (4/4), `VerticalSlice2CustomerCatalogExternalIT` (14/14), `DemoDataBootstrapExternalIT` (3/3), `NotificationExternalIT` (3/3), `VerticalSlice3CheckoutExternalIT` (40/40 after `c1ca72b`), `VerticalSlice5ExternalIT` (9/9), `VnPayOnlineCashExternalIT` (7/7), `VnPayPaymentExternalIT` (26/26), `VnPayReturnAndExchangeExternalIT` (27/27), `VnPayVoidAndReversalExternalIT` (23/23); **0 `HV000271`**, Flyway `61/61`.
  - Frontend: `vue-tsc -b` PASS, Vitest **40/40 files / 504/504 PASS** (0 Vue Router warnings), `vite build` PASS.
  - Real-browser acceptance (`REQ-UX-003`, [UX_UPGRADE_VERIFICATION_20261229.md](UX_UPGRADE_VERIFICATION_20261229.md)): **PASS** on `/test-browser/ux05/` and live V1–V61 demo stack (UX01–UX07, WebP 0 404s, Wave 5 Notifications inbox, `320/390/768/1440px` + 200% zoom equivalents); mobile comparison CSS polish applied (`97156bf`, `e516838`).
  - CI workflow: `.github/workflows/ci.yml` runs backend unit tests and frontend typecheck/test/build.

## Historical certified baseline

[FINAL_FREEZE.md](FINAL_FREEZE.md) records the historical core-system acceptance snapshot at HEAD `2302354b6dc01d58239d98924ec5ce7afca50cdd` with Flyway V1–V33. Its live OpenAI provider gate remains pending. That certificate applies strictly to its historical snapshot.

P5B is optional. When disabled or unconfigured, deterministic P5A merchandising, Storefront management, manual editing, Save Draft and Publish remain functional.

## Open gates

- `REQ-PAY-003`: external VNPAY sandbox certification (requires merchant credentials and public HTTPS IPN).
- `REQ-AI-003`: optional live OpenAI provider smoke (`OPENAI_API_KEY` absent).
- `REQ-SEC-004`: optional forgot-password / hashed reset-token lifecycle (awaits external email/SMS channel).

Architecture map: [ADR/README.md](ADR/README.md). Demo runbook: [DEMO.md](DEMO.md).
