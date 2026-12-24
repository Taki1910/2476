# Current baseline

## Working checkout reviewed on 2026-12-01

- Branch `codex/remediation-audit-20260913`, HEAD `b8eed94b7f0c501a9a9520e5b1982a9ef3c4d227`, with working-tree changes.
- SQL Server migrations run from V1 through V36. V34 adds inventory receiving, V35 adds manual VNPAY reconciliation, and V36 adds inventory transfers.
- See the [review and remediation entries](../.agent/CURRENT_STATE.md) for verification of this checkout and the limits of the evidence.

## Historical certified baseline

[FINAL_FREEZE.md](FINAL_FREEZE.md) records core-system acceptance for its working-tree snapshot at HEAD `2302354b6dc01d58239d98924ec5ce7afca50cdd` with Flyway V1–V33. Its live OpenAI provider gate remains pending. That verdict applies to the snapshot documented there.

P5B is optional. When disabled or unconfigured, deterministic P5A
merchandising, Storefront management, manual editing, Save Draft and Publish
remain functional.

The architecture map is [ADR/README.md](ADR/README.md), the demo runbook is
[DEMO.md](DEMO.md), and the freeze-preparation evidence and remaining boundary
are recorded in [FINAL_FREEZE.md](FINAL_FREEZE.md).
