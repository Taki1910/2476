# Current baseline

## Working checkout verified on 2026-12-29

- Branch `codex/remediation-audit-20260913` (merged cleanly to `main` after verification).
- SQL Server Flyway migrations run continuously from **V1 through V61**:
  - V34–V36: inventory receiving, manual VNPAY QueryDr reconciliation, and multi-line inventory transfers.
  - V37–V39: storefront media, operations read indexes, and void provider-outcome persistence.
  - V40–V53: Online VNPAY post-fulfillment returns, partial refunds, size exchanges, detached signed reversal evidence, and multi-attempt conflict resolution (`ADR-0048`).
  - V54–V57: Online COD and pay-at-pickup checkout, holds, expiry, cash collection, refusal, and reporting attribution (`ADR-0049`).
  - V58–V60: Vietnam two-level 34-province addresses, configurable delivery estimates, and branch sales-floor availability (`ADR-0050`).
  - V61: Wave 5 transactional in-app notifications outbox/inbox, delivery worker, and customer inbox API (`ADR-0051`).
- Verification receipts (2026-12-29):
  - Backend unit: `mvnw clean test` — **207/207 PASS**, 0 compiler deprecation/unchecked warnings, 0 Mockito JDK 25 dynamic-agent warnings.
  - Backend SQL Server acceptance (fresh disposable V1–V61 DB, `-Pacceptance -Duser.timezone=UTC`): **135/135 PASS** across `NotificationExternalIT` (3/3), `VerticalSlice3CheckoutExternalIT` (40/40), `VerticalSlice5ExternalIT` (9/9), and `VnPayPaymentExternalIT` (83/83).
  - Frontend: `vue-tsc -b` PASS, Vitest **36/36 files / 504/504 PASS** (0 Vue Router warnings), `vite build` PASS.
  - CI workflow: `.github/workflows/ci.yml` runs backend unit tests and frontend typecheck/test/build.

## Historical certified baseline

[FINAL_FREEZE.md](FINAL_FREEZE.md) records the historical core-system acceptance snapshot at HEAD `2302354b6dc01d58239d98924ec5ce7afca50cdd` with Flyway V1–V33. Its live OpenAI provider gate remains pending. That certificate applies strictly to its historical snapshot.

P5B is optional. When disabled or unconfigured, deterministic P5A merchandising, Storefront management, manual editing, Save Draft and Publish remain functional.

## Open gates

- `REQ-PAY-003`: external VNPAY sandbox certification (requires merchant credentials and public HTTPS IPN).
- `REQ-AI-003`: optional live OpenAI provider smoke (`OPENAI_API_KEY` absent).
- `REQ-UX-003`: remaining browser/visual acceptance gates.
- `REQ-SEC-004`: optional forgot-password / hashed reset-token lifecycle (awaits external email/SMS channel).

Architecture map: [ADR/README.md](ADR/README.md). Demo runbook: [DEMO.md](DEMO.md).
