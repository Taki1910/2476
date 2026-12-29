# Session Brief

task_id: TECH-DEBT-P0-P1-20261229
task_status: DONE
worker_lifecycle: COMPLETE
reconciliation: RECONCILED
generated_from: AGENTS.md; .agent ledger; docs/CURRENT_BASELINE.md; verified unit, SQL V61, and frontend runs on 2026-12-29

## Goal

Close P0 + P1 technical debt: complete Wave 5 transactional in-app notifications (ADR-0051), split optional password reset out of REQ-SEC-003, add CI & clean JDK 25 / compiler / router warnings, sync all living docs to V61, rotate CURRENT_STATE.md, clean verified-empty root leftovers + git gc, and merge cleanly to `main` (without pushing).

## Verified durable state

- Schema: SQL Server, Flyway **V1–V61** continuous.
- Historical certified baseline remains `docs/FINAL_FREEZE.md` (V1–V33).
- Wave 5 Notifications (`REQ-NOT-001`): `completed` for transactional in-app scope (all 16 events wired, conditional SQL claim/lease recovery/5-retry worker, 3 `/api/v1/notifications/**` endpoints).
- Security split: `REQ-SEC-003` (`completed`: BCrypt + `authVersion` revocation + no plaintext); `REQ-SEC-004` (`planned`: optional forgot-password / hashed reset tokens).
- Verification (2026-12-29): backend unit **207/207 PASS** (0 deprecation/unchecked warnings, 0 Mockito JDK 25 warnings); SQL Server V1–V61 acceptance **135/135 PASS**; frontend **36/36 files / 504/504 PASS**, `vue-tsc -b` + `vite build` PASS (0 Vue Router warnings).
- CI: `.github/workflows/ci.yml` added. No new frontend dependencies installed.

## Must preserve

- Historical certificates (`docs/FINAL_FREEZE.md`, `docs/PHASE_*_CERTIFICATION.md`) and `.agent/archive/CURRENT_STATE_2026_ARCHIVE.md`.
- Local `artifacts/` (gitignored evidence) and `frontend/test-browser/ux05/` (`REQ-UX-003`).
- Non-empty review folders `frontend-review-package/` and `frontend-review-package-compact/` (left untouched pending user decision).

## Open items

- `REQ-PAY-003` (VNPAY live sandbox), `REQ-AI-003` (live OpenAI smoke), `REQ-UX-003` (browser visual acceptance), `REQ-SEC-004` (forgot-password), `REQ-FUL-003` / `REQ-INV-002` (sandbox certification + deferred cash returns).

## Next exact action

Begin P2 technical-debt wave only when requested (split oversized services/tests/CSS, compress PNG product assets to WebP, remove deprecated v1 endpoints and reverse `platform` imports).
