# Current State

## Campaign Store UI — 2026-10-30

- Objective: add a four-campaign hero and collection links to the existing Store page; preserve catalog behaviors. Requirement IDs: user request (campaign hero, collections, existing discovery navigation, responsive layout).
- Observed baseline: intentionally dirty user-owned worktree; branch `codex/remediation-audit-20260913`, HEAD `b60b69f15273e96b73242ff6be13f5e4d89939ff`. Certified baseline remains `docs/FINAL_FREEZE.md`; do not promote certification from this task.
- Source findings: Vue 3/Vite, `CatalogView.vue`, query-driven `api.discovery`, category/collection fields and four local 3:2 product images; the original banner creatives are absent. Demo catalog maps campaigns to existing collection names (Court Originals, Metro Motion, Daily Essentials, After Hours).
- Research decision: ADAPT existing Vue Router/discovery and local campaign-matching images; no dependency, API, schema, or product ID added. Limitation: product artwork is available, campaign banner creative is not.
- Active skills: `shoe-commerce-skill-router` F0B91A40E6F53…; `reuse-first-research` B89EE711B3398…; `design-taste-frontend` AA194351B246B…; `superpowers:brainstorming` 7.0.1 / 61A7EF9186521…; Ponytail full per user instruction. Resource mode: conservative, single agent, quota unknown.
- Verification: campaign route/asset-config tests PASS (5/5); frontend suite PASS (392/392); `npm.cmd --prefix frontend run typecheck` PASS; production build PASS (111 modules); `git diff --check` PASS. Browser visual verification is UNVERIFIED: the in-app browser timed out reaching local Vite, and Windows browser automation stopped before further UI actions because it could not determine the current URL. No backend was started. The project has no lint script.
- Outcome: campaign cards and hero use the existing collection discovery query; existing catalog tests pass, including six-item preview/show-all behavior. Responsive CSS is implemented for two-column tablet and single-column mobile cards, but browser viewport acceptance remains open. Exact supplied banner creatives were not found; only matching product photos are present and used provisionally.
- Exclusions: backend/API/schema changes, product ID routing, unrelated dirty worktree changes, Git state changes.
- Exclusions: backend/API/schema changes, replacing missing banner art with unrelated/generated media, product ID routing, unrelated dirty worktree changes, Git state changes.

## Incremental milestone reconciliation — 2026-10-20

Documentation-only check against current dirty working tree; certified baseline remains `docs/FINAL_FREEZE.md`. No tests, browser, benchmark, backend, database or Git state-changing operation was run. The user's current milestone statement supplies the technical-PASS outcome; matching source and regression cases are present, but fresh command/exit-code receipts for these four later slices were not found in this workspace. Do not promote release acceptance from that statement.

| Slice | Current classification | Source and evidence boundary |
| --- | --- | --- |
| REQ-UX-003 / UX01 comparison cache | IMPLEMENTED; TECHNICAL_PASS reported; ACCEPTANCE_PENDING | `frontend/src/components/ProductComparison.vue` refetches on reopen, clears the old value during refresh and guards request epochs. `frontend/src/product-comparison.test.ts` has mounted price-change, 404/retry and stale-response cases. The old 2026-10-15 "fix cache revalidation" recommendation is superseded for implementation; visual acceptance remains open. No SOURCE_MISMATCH observed. |
| ADR-0029 / BR-CHK-109 Guest Cart | IMPLEMENTED; TECHNICAL_PASS reported for cross-tab merge and stale login remediation; backend race INCONCLUSIVE | `frontend/src/cart.ts` uses a Web Lock, storage reread and merge marker; `frontend/src/session.ts` guards pending/superseded login and session checks. `cart.test.ts`, `session.test.ts` and registration cases in `cart-flow.test.ts` cover these paths. The user reports two RED→GREEN regressions; their execution logs were not found, so the exact run/exit codes remain unverified here. Do not restart the backend authentication or cart-race investigation. |
| SEARCH-01 typo/performance | IMPLEMENTED; TECHNICAL_PASS reported within measured scope; performance acceptance beyond that scope unverified | `CatalogDiscovery.java` contains bounded typo suggestions after exact results, and `CatalogDiscoveryTest.java` contains typo/noise/constraint cases. The current diff retains the implementation. Benchmark inputs, timings and command receipt were not found locally; do not infer wider performance certification. |
| SEARCH-02 autocomplete | IMPLEMENTED; frontend TECHNICAL_PASS reported; endpoint/browser ACCEPTANCE_PENDING | `CatalogView.vue` contains debounced, bounded, keyboard-accessible suggestions with stale-response guards. `cart-flow.test.ts` contains mounted autocomplete cases. Current source retains the implementation; no SOURCE_MISMATCH observed. |

UX05 remains `PENDING_TOOL_RETRY` / ENVIRONMENT_BLOCKED for remaining browser and visual acceptance. The Release investigation remains CLOSED. Earlier notes below that call UX01 or typo/autocomplete implementation pending are historical and superseded by this checkpoint. No active unimplemented task is sufficiently admitted and unblocked for selection: `NO ELIGIBLE ACTIVE TASK — USER DECISION REQUIRED`. Keep all outstanding browser/performance acceptance in pending backlog; do not reactivate deferred scope.

## UX05 latest — 2026-10-20

Old Release investigation CLOSED: NON_REPRODUCIBLE WITH TEST-ONLY TELEMETRY; ROOT CAUSE UNKNOWN; NO PRODUCT DEFECT ESTABLISHED. Telemetry retained, behavior unchanged, no Release scenario run this continuation. UX05 PENDING_TOOL_RETRY: Edge id3 unavailable; only IAB/MCP Apps exposed. Safe frontend Vite startup reported ready but IAB timed out and shell curl failed; own process received Ctrl+C. Remaining fresh mobile late-A,403 keyboard recovery-A and prepared timeline/layout screenshot gates NOT RUN. Prior366/366 is historical, no fresh promotion. REQ-UX-003 IN_PROGRESS; UX01 deferred. See latest receipt. Routing: router + existing harness REUSE + verification-before-completion, single agent, quota UNKNOWN; source/backend/DB/Git unchanged.



## UX05 browser checkpoint — 2026-10-20

Fresh isolated Edge behavior gates passed: mobile390x844 delayed/late-A/403 keyboard retry/404/network retry/account switch; desktop1440x900 EN pickup+delivery timeline and401 clearing. Full frontend366/366, production build/typecheck and harness typecheck PASS. Full UX05 acceptance still pending reliable visual no-clipping/occlusion evidence: MCP captures show inconsistent stitching/sticky-header placement. Release click failure now localized before handler; Enter acknowledged and recovered. Production unchanged; no backend/DB/Git mutation. REQ-UX-003 IN_PROGRESS; UX01 deferred. Latest detailed receipt: docs/UX_UPGRADE_VERIFICATION_20261015.md, 2026-10-20 browser recovery receipt. Earlier blocked-host sections below are historical.



## UX05 host-side handoff — 2026-10-17

CASE D: no confirmed trusted host execution channel outside sandbox. Host HTTP/browser UNTESTED; namespace relationship UNKNOWN. No network retry this phase. Inspected dev script (vite only) and proxy; handoff uses process-local DEMO_API_TARGET=http://127.0.0.1:0 to prevent real backend access. Normal host PowerShell listener/curl and fresh private browser evidence required; exact commands in latest UX_UPGRADE_VERIFICATION_20261015.md section. Router + reuse-first-research + debugging + sneaker-store-user-flow-qa; REUSE, single agent, quota UNKNOWN. UX05 implemented / BROWSER ACCEPTANCE BLOCKED; mocked A-F NOT RUN, real-stack PENDING, no new defect. Historical freeze unchanged, REQ-UX-003 IN_PROGRESS, UX01 deferred. Next action: interpret user's same-host startup/listener/HTTP/browser evidence before controlled fixtures. No application, backend, DB, Git or security changes.


## UX05 safe recovery checkpoint — 2026-10-17

UX05 BROWSER ACCEPTANCE BLOCKED. Fresh Vite ready (session10908), browser localhost/127.0.0.1 timeout; same-context shell HTTP forbidden by socket permissions. Process/listener visibility insufficient to identify host ownership or prove separate network namespace. Registry confirms SQL instance AN=MSSQL16.AN; Service Manager permission denied, running state UNKNOWN. Backend not started: demo runner/Flyway can write, catalog reads can trigger payment/promotion/reservation/order expiry. No proven read-only runtime. Own Vite session stopped; application hash unchanged. 358/358 remains historical, mocked browser and real-stack scenarios NOT RUN. Keep REQ-UX-003 IN_PROGRESS and UX01 deferred. Latest receipt: docs/UX_UPGRADE_VERIFICATION_20261015.md, safe browser recovery section. Next: establish permitted host/browser loopback reachability, then controlled frontend fixtures; real stack requires proven safe data boundary. No new privileges, Git or DB operations.


## UX05 browser acceptance checkpoint — 2026-10-17

UX05 BROWSER ACCEPTANCE BLOCKED. Browser initially refused frontend5173 and backend8081; authorized Vite startup reported ready but browser then timed out to127.0.0.1:5173. The attempt's own foreground process was interrupted afterward. Get-Service reports MSSQL$AN not found in visible environment; listener query fails CIM access, so SQL host state/datasource remain UNKNOWN. Historical demo datasource is shoe_commerce_experience_20261013; backend demo bootstrap can seed/synchronize data, so no backend restart under no-data-change constraint. No elevation/DB/Git/application mutation. Router + unchanged reuse-first-research B89EE711 + browser verification; CONSERVATIVE single agent, quota UNKNOWN. Source hash unchanged; 358 tests remain historical. All live UX05 gates including flicker remain unverified. Next exact action: establish browser-reachable existing demo without seed/migration/data changes, then execute live acceptance. UX01 research/implementation waits until UX05 acceptance. Receipt: docs/UX_UPGRADE_VERIFICATION_20261015.md, 2026-10-17 section.

## Active UX05 correction (2026-10-15)

Completion checkpoint: one-line OrderStatusView read reset and seven mounted regressions added. RED 4 expected failures / 2 existing-guard passes, GREEN focused 176/176, final full 358/358 across 31 files; typecheck/build and diff check PASS. Skill activation PASS for incumbent; SKILL INSTALLATION INCOMPLETE remains. Browser attempted 5173 and received connection-refused; service-manager access denied, SQL state UNKNOWN. UX05 NOT YET ACCEPTED; REQ-UX-003 stays in_progress. Next exact action: restore access to the existing isolated demo through normal authorized runtime setup, then verify UX05 denied refresh/account change/network retry and VI/EN/keyboard in browser. No new feature, database or Git mutation performed. Detailed receipt: docs/UX_UPGRADE_VERIFICATION_20261015.md, UX05 correction section.

User authorizes UX05 only. Research Decision ADAPT: clear previously loaded order on each new read, expose private details/actions only after a successful current read, preserve retry and existing generation/idempotency guards. Existing API/session/errorCopy handle 401 session expiry, 403 denial, 404 unavailable and temporary network failures distinctly. Reuse Transfer read-failure clearing; no new dependency/API/domain rule. Before-copies: artifacts/ux05-20261015. Observed HEAD b60b69f with user-owned dirty tree; certified V33 unchanged. Primary systematic-debugging; support router, existing reuse-first-research B89EE711, TDD, verification and Ponytail full. Skill activation available from .codex/skills; .agents target absent and requested installer/snippets missing: SKILL INSTALLATION INCOMPLETE. CONSERVATIVE, single agent, quota/cost UNKNOWN; next step mounted RED tests, minimal fix, focused/full frontend and optional safe demo browser checks.

## Research-skill and feature reconciliation checkpoint (2026-10-15)

- Objective / IDs: audit the requested research-skill integration and feature status; REQ-UX-003, REQ-INV-002 and relevant historical/deferred IDs. This is an audit and execution plan, not admission of search/autocomplete or deferred features.
- Observed baseline: `codex/remediation-audit-20260913`, HEAD `b60b69f15273e96b73242ff6be13f5e4d89939ff`, intentionally dirty user-owned tree; V1–V36 migration source. Certified baseline remains `docs/FINAL_FREEZE.md` (V33). No database was accessed or changed.
- Primary skill: shoe-commerce-skill-router `F0B91A40`; support: existing reuse-first-research `B89EE711`, session-continuity `54DC6217`, hybrid-engineering-router `814B2F75`, Ponytail full. Reason: inspect skill compatibility, research decisions and historical/current feature evidence. Exclusions: no application feature work, new provider/dependency, Git mutation, protected database change, promotion or certification.
- Resource mode: CONSERVATIVE, one inline agent; current subscription quota and exact token cost UNKNOWN. Loaded current ledger, ADR-0029, UX plan/report, relevant source/tests and public official references. No worker delegated.
- Result: `docs/REUSE_RESEARCH_FEATURE_RECONCILIATION_20261015.md`. Registry/matrix 47/47 IDs: 38 completed, 2 in progress, 4 planned, 2 superseded, 1 cancelled. UX01/UX05 review findings remain; registration merge journey and typo/autocomplete acceptance remain unproven. Historical receipts were not rerun.
- Skill package: requested installer/two AGENTS snippets absent in searched locations. Existing Markdown-only `.codex/skills/reuse-first-research` was statically inspected; no new install or AGENTS edit. Instruction-only research gate exists, activation in a fresh session unverified.
- Next exact action: open a separate UX05 implementation slice, reproduce success→403/404 stale order content, adapt `OrderStatusView.vue`, add mounted regression, run focused/full frontend and browser account-switch checks. Keep server authorization and finance untouched. Installation can resume only when the requested complete package/installer is supplied or located and reviewed.

## Project position

- Project Memory / Requirement Ledger upgrade: completed 2026-10-07.
- Latest verified product baseline: `docs/FINAL_FREEZE.md`.
- Verified baseline verdict: core system ready; optional P5B live-provider smoke pending.
- Current branch: `codex/remediation-audit-20260913`.
- Current HEAD observed during REC-001 recovery: `3170a896cd7cbe6f9575a4cbfeb1651cb1d8697f`.
- Working tree is intentionally dirty and user-owned; HEAD alone is not the baseline.

## Active task

`DEMO-SEED-20261013` is complete: satisfy the user's 2026-10-13 request for
sample data to try the application. Treat this as disposable local demo setup,
not a new business rule. Reuse the existing idempotent `demo` bootstrap and
`docs/DEMO.md` flow in a new, uniquely named SQL database; verify the actual
seed and provide a working local path to the UI. Do not write to the protected
`shoe_commerce`, rebuild, upgrade, acceptance or V36 candidate databases, and
do not promote a datasource or change the certified baseline.

### Routing and resource checkpoint (2026-10-13 13:56 +07)

- Observed source: branch `codex/remediation-audit-20260913`, HEAD
  `b60b69f15273e96b73242ff6be13f5e4d89939ff`, clean tracked worktree at
  routing. Certified baseline remains `docs/FINAL_FREEZE.md`.
- Primary workflow: Hybrid Engineering Router with existing demo bootstrap;
  support: Shoe Commerce Router, Session Continuity, Ponytail full and
  Verification. Existing seed and demo documentation are the implementation
  source; no new dependency or business-data SQL planned.
- Resource source: Codex usage tool at 13:56 +07 reports 26% used in the
  5-hour window and 4% in the weekly window. Tool/verification cost estimate
  UNKNOWN; mode CONSERVATIVE, one local disposable database and one inline
  worker, with verification/state handoff reserve.
- Next exact action: inspect SQL connectivity and instance, create a distinct
  empty demo database only after an absence check, run Flyway plus existing
  bootstrap against it, verify counts and API/UI. If local runtime access
  fails, preserve a reproducible setup path without touching protected data.

### Setup checkpoint (2026-10-13 14:10 +07)

- User explicitly approved a new `shoe_commerce_experience_20261013` demo
  database. Its name was absent, it was created empty on `AN\\AN`, and JDBC
  connected with Windows integrated authentication through the machine name;
  no SQL login or stored secret was added.
- Current-source backend package built; the first start applied Flyway V1-V36
  successfully but stopped before `DemoDataBootstrap` because port 8080 was
  occupied by another process. That process was not stopped or changed.
- Exact pre-edit Vite config is copied to
  `artifacts/demo-experience-20261013/vite.config.ts.before`. The proxy now
  accepts a process-local `DEMO_API_TARGET` so the isolated backend can use
  port 8081 while the normal 8080 default stays intact.
- Next exact action: start backend on 8081, confirm the seed counts in the new
  database, run Vite with `DEMO_API_TARGET=http://127.0.0.1:8081`, then verify
  the customer catalog and demo login from the actual UI.

### Completion checkpoint (2026-10-13 14:18 +07)

- The isolated database `shoe_commerce_experience_20261013` contains 36
  successful Flyway migrations, 18 products, 73 variants, 146 inventory
  balances, 5 demo accounts and 134 synthetic orders. Negative/over-reserved
  balances, duplicate SKUs and failed migrations each total zero.
- Backend `demo` profile runs on `127.0.0.1:8081` with Windows integrated SQL
  auth; Vite runs at `http://127.0.0.1:5173/` with a process-local proxy target
  of `http://127.0.0.1:8081`. Both listeners were verified loopback-only.
  Port 8080 and all pre-existing databases were left untouched.
- Browser verification: catalog rendered the 18-product sample with imagery;
  `manager.demo` logged in and viewed populated fulfillment work. The browser
  tab was left open for the user. `artifacts/demo-experience-20261013/README.md`
  records accounts, process IDs/logs and rollback details.
- Final browser reload at 14:34 +07 again showed the logged-in manager and 18
  products through the loopback Vite/API route. The storefront screenshot in
  the ignored artifact folder was refreshed and the tab marked deliverable.
- Current-source backend package and frontend production build passed. No new
  business-data SQL, new dependency or provider call was added. The Vite proxy
  still defaults to port 8080 when `DEMO_API_TARGET` is unset.

`AUTONOMOUS-UX-20261013` is complete under existing `REQ-UX-001`: the
narrow-screen staff navigation is a named, keyboard-operable Operations menu,
and the cart success toast follows the active VI/EN locale. The user's
2026-10-13 request delegated implementation and design choices. No business
rule, API, datasource, provider or publication state changed in this slice.

### Routing and resource checkpoint (2026-10-13 09:21 +07)

- Observed source: branch `codex/remediation-audit-20260913`, HEAD
  `3170a896cd7cbe6f9575a4cbfeb1651cb1d8697f`, intentionally dirty
  user-owned working tree. Certified baseline remains `docs/FINAL_FREEZE.md`;
  V36 candidate remains unpromoted.
- Primary workflow: Hybrid Engineering Router `814B2F75`; support: Shoe
  Commerce Router `F0B91A40`, Session Continuity, Impeccable 4.1.1
  `9D124382`, UI/UX Pro Max `305A7527`, Superpowers Brainstorming
  `A32D2255` (user delegated design choice), TDD `64B03FCE`, Verification,
  Ponytail full `46A57E26`. Loaded: router routing/resources, hybrid
  routing/conflict policy, continuity/resources, Impeccable polish/craft floor,
  UI/UX quick reference, TDD and good-tests reference. No new skill or dependency.
- Resource source: Codex usage tool at this checkpoint reports 89% used in the
  5-hour window and 76% in the weekly window. Tool/verification token cost is
  UNKNOWN; mode CONSERVATIVE, one bounded inline slice, no workers, reserve for
  frontend test/typecheck/build and state handoff.
- Exclusions: Return/inspection, notifications, live AI/VNPAY calls, public
  callback, datasource promotion, protected database mutation, Git state
  changes and new domain semantics. Exact next action: preserve touched-file
  copies, write behavior tests, observe RED, make the smallest UI fix, then run
  relevant verification and update this record.

### Completion checkpoint (2026-10-13 12:51 +07)

- Exact pre-slice copies and rollback instructions:
  `artifacts/autonomous-ux-20261013-before/README.md` (ignored local artifact).
  No prior user-owned work was reset or staged.
- TDD: new Operations-menu permission/discovery test and VI/EN cart toast
  regression failed before the implementation and passed afterward.
- Full frontend: 29 files, 330/330 tests passed; Vue TypeScript check passed;
  production build passed (105 modules, large-chunk warning).
- Browser: desktop menu opened with permission-gated links; at 390x844 the
  one-column menu exposed all links. A 1 px menu overflow found visually was
  corrected; document scrollWidth = clientWidth = 375 afterward. The preview
  server used synthetic session data and did not connect to a database.
- `git diff --check` passed. This is post-freeze UI evidence, not promotion of
  the older certified baseline or of the V36 database candidate.

`POST-AUD03-GATE-CLOSURE` remains complete. Separate user approval was
previously required for V36 datasource promotion and for admission/execution
of the `REQ-PAY-003` sandbox campaign; this UI slice does neither.

### Gate-closure checkpoint (2026-10-13)

- Real Windows-host browser verification reached the explicitly configured V36
  candidate. Desktop 1440x900 and mobile 390x844 rendered successfully with no
  document-level horizontal overflow and no console warning/error. Inventory
  Transfer validation plus `DRAFT -> DISPATCHED -> RECEIVED`, lifecycle evidence,
  VI/EN, storefront discovery, PDP selection, empty cart and Operations navigation
  were visibly verified.
- Recommended visual follow-ups only: the mobile global navigation intentionally
  uses a contained horizontal scroller, and an already-rendered success toast
  retains its original language when the locale changes mid-session. Neither
  hides a critical action or changes business state.
- Candidate audit: 18 storefront products with media, 146 scoped stock rows,
  `469 onHand - 11 reserved = 458 available` and zero invariant violations. It
  contains two completed synthetic Transfers (three lines/four units), including
  the new visual-gate transfer, plus the previously identified cancelled checkout
  smoke artifact. No HOME revision or public offer is published; fallback HOME
  remains usable, so this is missing demo configuration rather than a V36 defect.
- Promotion assessment: `V36 DEMO PROMOTION READY`. No datasource was changed.
  A pristine presentation candidate may instead be restored from the verified
  V35 backup and migrated to V36 under separate authorization.
- REQ-PAY-003 preparation is recorded in
  `docs/REQ-PAY-003-VNPAY-SANDBOX-CERTIFICATION-PLAN.md`. Official VNPAY 2.1.0
  PAY/IPN/Return/QueryDr/SIT material was reconciled; focused payment tests passed
  17/17 and Transfer frontend tests passed 2/2. Merchant credentials, approved
  public HTTPS IPN and live sandbox evidence remain absent. No provider call,
  tunnel, database promotion or feature implementation occurred.
- Requirement state is unchanged: AUD-03 DONE; REQ-INV-002 IN_PROGRESS;
  Physical-return movement NOT IMPLEMENTED and blocked by REQ-FUL-003;
  REQ-FUL-003 NOT ADMITTED; REQ-PAY-003 PLANNED / certification preparation.

## Active routing record (2026-10-13, gate closure)

- Objective / IDs: close remaining POST-AUD03 visual/demo-readiness evidence and
  prepare `REQ-PAY-003` for a separately approved VNPAY sandbox campaign. This is
  a temporary gate/preparation instruction, not a new requirement or admission.
- Observed baseline: branch `codex/remediation-audit-20260913`, HEAD
  `3170a896cd7cbe6f9575a4cbfeb1651cb1d8697f`, intentional user-owned dirty tree,
  continuous migration source V1-V36. Certified baseline remains
  `docs/FINAL_FREEZE.md`; V36 candidate remains unpromoted.
- Primary skill: Hybrid Engineering Router
  `814B2F750453FE68DAD9224C38E957A4D8EFBE59484F929EDE2A764BE71917BF`.
  Support: Shoe Commerce Router `F0B91A40E6F5374EB7C836FA0C263F1921A8B4D9A7B5386EB33DA78D0E4C1266`,
  Computer Use `8211E4B11A19A0DC4F0ACE91096C74C5B36037CA4CB2C8988F0F535BB209E951`,
  Source-Driven Development `719D4E54083C90DED62112FB41DF3DBC4619309118EE0E6AA4D846F92D8204AF`,
  Session Continuity `54DC62170C76AA0D90A7809FCD4B7C432A8D5807BF038EC199A7315EF721716E`,
  Security `287E2A2850F9D9FCEC68A0DBF2CF20EE587928BEADCEF4937AEB120754915CB6`,
  Ponytail full `46A57E26A2632E7FA40EAE6A3CF3011CCDC4D8DB19D8F8617907D6B5DEEF055E`.
- Reason: this phase crosses local browser execution, SQL/demo integrity, payment
  security and source-based certification planning but authorizes no new product
  behavior. Existing tooling and contracts must be reused; no dependency install.
- Exclusions: no promotion, protected-database mutation, new clean candidate,
  external VNPAY transaction, public tunnel, secret capture/logging, refund,
  Return/exchange, notification or other backlog implementation.
- Resource mode was CONSERVATIVE and single-agent; quota/telemetry UNKNOWN. This
  routing record is completed by the gate-closure checkpoint above.

### POST-AUD03 completion checkpoint (2026-10-13)

- Candidate `shoe_commerce_v36_demo_candidate_20261012_232455` was restored from
  the protected V35 demo COPY_ONLY/CHECKSUM backup and migrated to V36. Flyway
  36/36, Hibernate validation, DBCC CHECKDB, constraints and inventory invariants
  passed; pre/post migration V35 business counts/checksums matched.
- Controlled synthetic real-stack evidence includes one two-line completed
  Transfer, exact replay/conflict/scope checks, checkout create/cancel, and
  representative public and operations reads. The candidate is usable but is
  not a promoted or certified baseline.
- Fresh disposable V1->V36 SQL regression passed 68/68; frontend passed 329/329,
  typecheck and production build. Browser access to localhost/LAN was blocked by
  the environment, so desktop/mobile visual verification is explicitly NOT
  VERIFIED. Transfer rendered-component/browser coverage remains Recommended.
- Independent integration review found no Critical or Required issue across
  correctness, transactions/locks, security/API, frontend recovery and migration/
  shared-state behavior.
- Registry and matrix reconcile exactly at 46 IDs: 38 completed, 1 in_progress,
  4 planned, 2 superseded and 1 cancelled. `REQ-INV-002` remains in progress only
  for Physical Return, which is NOT IMPLEMENTED and remains blocked by
  `REQ-FUL-003` Return/inspection evidence.
- Protected `shoe_commerce` V20, rebuilt demo V35 and upgrade-copy V35 remained
  ONLINE and unmodified. Temporary processes, SQL principal and disposable SQL
  database were removed; the verified backup and candidate were preserved.
- Recommended next target is `REQ-PAY-003` live VNPAY sandbox certification,
  subject to separate admission and credentials. `REQ-NOT-001` ranks second;
  `REQ-FUL-003` is postponed pending policy decisions. No status was changed.

## Continuation routing record (2026-10-13)

- Objective / IDs: continue `POST-AUD03-INTEGRATION`; complete the pending
  independent review, full-ledger reconciliation and ranked proposal using only
  existing requirement/task IDs. No new product requirement is introduced.
- Observed baseline: branch `codex/remediation-audit-20260913`, HEAD
  `3170a896cd7cbe6f9575a4cbfeb1651cb1d8697f`; the intentional user-owned
  REC-001/AUD-01/AUD-02/AUD-03 dirty worktree is unchanged in scope.
- Historical evidence at that checkpoint: isolated V35->V36 candidate migration,
  real HTTP/SQL smoke, fresh V1->V36 migration, focused SQL 68/68, frontend
  329/329, typecheck and build PASS. Visual browser access was environment-
  blocked then; the later gate-closure checkpoint above supersedes that gap.
- Primary skill remains Hybrid Engineering Router; supporting skills are Shoe
  Commerce Router, Session Continuity, Code Review and Quality, Source-Driven
  Development, Systematic Debugging and Ponytail full. Skill content is unchanged
  from the recorded hashes; no reload beyond the mandatory router was needed.
- Exclusions / resource mode: no feature implementation, candidate promotion,
  physical Return, live provider effects, Git state mutation or protected-DB
  mutation. CONSERVATIVE single-agent continuation; quota estimate UNKNOWN.
- Next exact action: independently inspect the AUD-03/shared-state diff, then
  reconcile registry/matrix/task status and research/rank at most three existing
  next-milestone IDs.

## Active routing record (2026-10-12, post-AUD-03)

- Objective: prepare an isolated V36 demo candidate from the protected V35 demo,
  run controlled real-stack/integrity verification, review AUD-03 integration,
  reconcile the full backlog and rank up to three existing next-milestone IDs.
- Baseline observed: branch `codex/remediation-audit-20260913`, HEAD
  `3170a896cd7cbe6f9575a4cbfeb1651cb1d8697f`; worktree remains intentionally
  dirty with user-owned REC-001/AUD-01/AUD-02/AUD-03 changes.
- Database boundary: preserve `shoe_commerce`, `shoe_commerce_rebuild_20261012`,
  `shoe_commerce_upgrade_v20_20261012`, certification databases and all existing
  backup artifacts. Only a new collision-free candidate may be created/restored;
  no promotion, in-place migration, clean, repair, baseline or reseed.
- Primary workflow: Hybrid Engineering Router
  `814B2F750453FE68DAD9224C38E957A4D8EFBE59484F929EDE2A764BE71917BF`;
  support: Shoe Commerce Router `F0B91A40E6F5374EB7C836FA0C263F1921A8B4D9A7B5386EB33DA78D0E4C1266`,
  Session Continuity `54DC62170C76AA0D90A7809FCD4B7C432A8D5807BF038EC199A7315EF721716E`,
  Code Review and Quality `8F3CABCA581BBF7CB5F0ADD3F7454E7A4523F9D4353A6A4A217E6FA515309612`,
  Source-Driven Development `719D4E54083C90DED62112FB41DF3DBC4619309118EE0E6AA4D846F92D8204AF`,
  Ponytail full.
- Loaded references: Hybrid routing/conflict policy; Session Continuity workflows
  and resource/worker continuity; complete canonical `.agent` ledger; relevant
  architecture/domain/security/ADR evidence is the next read step.
- Exclusions: no next-feature implementation, physical Return, partial receipt,
  refund/exchange expansion, database promotion, modification of V1-V36, Git
  state change, live payment effects, fake historical evidence or full project
  certification.
- Resource mode: CONSERVATIVE. Account telemetry observed 2026-10-12: 33% used
  in the 5-hour window and 52% used in the weekly window; remaining task/tool
  cost is uncertain, so work stays single-agent and checkpointed with verification
  reserve. No delegation is authorized by this routing record.

## Active routing record (2026-10-12)

- Objective / requirement: implement the approved multi-line Inventory Transfer
  lifecycle `DRAFT -> DISPATCHED -> RECEIVED`, including location authorization,
  idempotency, deterministic locking, provenance and the required SQL/frontend
  acceptance evidence.
- Baseline: re-observed branch `codex/remediation-audit-20260913`, HEAD
  `3170a896cd7cbe6f9575a4cbfeb1651cb1d8697f`, V1-V35 migration source and the
  intentional user-owned dirty REC-001/AUD-01/AUD-02 worktree.
- Database boundary: preserve `shoe_commerce`, `shoe_commerce_rebuild_20261012`,
  `shoe_commerce_upgrade_v20_20261012` and existing backup artifacts; destructive
  migration/concurrency verification may target only a separately named,
  explicitly configured disposable database created for this task.
- Primary skill: Superpowers Executing Plans `F38E8F2D`; support: Shoe Commerce
  Router `F0B91A40`, Hybrid Engineering Router `814B2F75`, TDD `64B03FCE`,
  API/interface `5DAFD0C4`, Security `287E2A28`, Session Continuity `54DC6217`,
  Verification `2BEFE7FC`, Ponytail full.
- Exclusions: no physical return, REQ-FUL-003, refund/exchange expansion,
  partial receipt, post-dispatch reversal, server automatic retry, new retry
  framework, full project certification or next backlog item.
- Resource mode: CONSERVATIVE; quota/telemetry UNKNOWN; one inline worker and no
  new implementation delegation; the user-authorized independent reviewer is
  retained for one bounded re-review. Estimated next slice: focused frontend and
  SQL test edits plus verification/re-review; tool and token cost UNKNOWN, with
  mandatory verification reserve. Outcome: both Required findings were closed;
  the 68-test SQL batch, full frontend gates and independent re-review passed.
  No next backlog item is selected.

### AUD-03 completion checkpoint (2026-10-12)

- Implemented multi-line Transfer `DRAFT -> DISPATCHED -> RECEIVED` with
  `INVENTORY_TRANSFER`, exact source/destination Location scope, actor/key/action/
  payload idempotency, canonical Location-then-Variant locks and immutable
  `TRANSFER_OUT`/`TRANSFER_IN` provenance.
- Focused domain/controller tests: 7/7 PASS. Disposable SQL Server acceptance:
  68/68 PASS across Transfer, AUD-01 contention, REC-001 inventory,
  checkout/reservation and POS suites; no failures, errors or skips.
- V36 fresh V1->V36 and existing V35->V36 migration test: PASS. Disposable DB
  `DBCC CHECKDB`, table-specific constraint checks, migration history and manual
  inventory/transfer/provenance invariants: PASS / zero violations.
- Frontend: 28/28 files and 329/329 tests PASS; focused Transfer 2/2, typecheck
  and production build PASS. `git diff --check` PASS.
- Security/API/five-axis code review and independent remediation re-review: PASS
  after bounding the scoped history read to the newest 100 transfers and adding
  frontend lifecycle evidence plus SQL negative/rollback proof; no remaining
  Critical or Required findings.
- Protected databases remain ONLINE and unchanged at V20/V35/V35. V36 was used
  only on the three explicitly disposable AUD-03 databases; the temporary SQL
  login was removed.
- Full backend `mvn test` was additionally attempted but is not an AUD-03 gate;
  Java 25 Mockito self-attach broke the Surefire pipe before suite execution.
  Required focused and SQL suites all completed independently and passed.

## Prior database recovery routing record (2026-10-12)

- Objective / requirement: DB-RECOVERY-01 controlled fresh V1-V35 database and
  synthetic demo rebuild protecting REQ-INV-002 / AUD-03.
- Baseline: observed branch `codex/remediation-audit-20260913`, HEAD
  `3170a896cd7cbe6f9575a4cbfeb1651cb1d8697f` plus user-owned dirty REC-001,
  AUD-01 and AUD-02 work. Certified baseline remains `docs/FINAL_FREEZE.md`.
- Outcome: created only `shoe_commerce_rebuild_20261012` after absence proof,
  applied V1-V35, ran the authorized synthetic demo bootstrap with external
  integrations disabled, verified it, and separately verified V20->V35 on
  `shoe_commerce_upgrade_v20_20261012` restored from a COPY_ONLY backup.
- Primary skill: Superpowers Executing Plans `F38E8F2D`; orchestration and
  support: Shoe Commerce Router `F0B91A40`, Hybrid Engineering Router
  `814B2F75`, Systematic Debugging `808FC571`, Session Continuity `54DC6217`,
  Verification Before Completion `2BEFE7FC`, Ponytail full `46A57E26`.
- Exclusions: no modification/drop/overwrite of any existing database; no
  migration edit, clean, repair, baseline or manual history edit; no live VNPAY,
  OpenAI or notification call; no full certification or AUD-03 implementation.
- Resource mode: CONSERVATIVE; quota/telemetry UNKNOWN; one inline worker, no
  delegation. Database creation and synthetic seeding are explicitly authorized
  only for the named rebuild target; upgrade verification must use a separate copy.

### DB-RECOVERY-01 completion checkpoint (2026-10-12)

- Original `shoe_commerce` remains ONLINE at Flyway V20 with the same creation
  date and 16 permission rows; no schema or data mutation was applied to it.
- Rebuild target is ONLINE at V35: 35/35 successful migrations, zero failed or
  duplicate versions, and Flyway source validation passed.
- Authorized `DemoDataBootstrap` produced SYNTHETIC DEMO DATA: 18 products, 73
  variants, 146 balances, 5 accounts, 134 orders and 117 stock movements.
- `DBCC CHECKDB` passed. All constraints are enabled/trusted; table-by-table
  checks found zero violations. SQL Server's aggregate `DBCC CHECKCONSTRAINTS`
  reports a collation-combination error for `catalog_product_variant`, but all
  nine checks/FK/unique constraints on that table pass individually and the
  equivalent manual predicate check returns zero violations.
- Isolated V20 copy applied V21-V35 successfully. Fresh and upgraded schemas
  match semantically across tables, columns, checks, FKs, defaults and index
  definitions; only two SQL Server-generated PK names differ.
- Rebuild verdict: `DB REBUILD PASSED — READY FOR PRE-AUD03`.
- Independent rerun verdict: `DB PREFLIGHT PASSED`; database gate is open, but
  AUD-03 was not started.

### PRE-AUD03 checkpoint (2026-10-12)

- SQL Server `AN\AN` 16.0.1200.5 Developer Edition; candidate target
  `shoe_commerce`, ONLINE/FULL, created 2026-09-05. No active application session
  or process-level datasource/profile configuration was observed.
- Repository migrations are continuous V1-V35. Database history is successful
  V1-V20 only; all applied checksums match source, with V21-V35 pending.
- Target has 34/52 expected business tables; 18 are missing. Core business tables
  contain zero rows; only base role/permission reference rows remain.
- `DBCC CHECKDB` and `DBCC CHECKCONSTRAINTS` exited 0; read-only orphan,
  duplicate, constraint-trust and inventory invariant checks returned zero
  violations, but empty data cannot establish business/demo readiness.
- No `.bak`/`.bacpac` or matching `msdb` backup history was found. Migrations,
  demo bootstrap, isolated acceptance databases and a two-row historical
  inventory snapshot are rebuild/reference evidence, not verified recovery of
  the deleted database or historical transactions.

## Completed routing record (2026-10-11)

- Objective / requirement: REQ-PAY-004 / AUD-02 only — authorized manual QueryDr
  reconciliation of existing ambiguous VNPAY payment attempts, with verified
  provider evidence, legal idempotent local transition, audit and operations UI.
- Baseline: observed HEAD `3170a896cd7cbe6f9575a4cbfeb1651cb1d8697f` plus
  user-owned dirty REC-001/AUD-01 changes; the certified baseline remains
  `docs/FINAL_FREEZE.md` and is not promoted by this task.
- Outcome: manual QueryDr provider contract, durable command/API, SQL migration,
  operations UI, documentation and independent financial-code review completed.
- Active skills: Shoe Commerce Skill Router; Hybrid Engineering Router;
  Source-Driven Development; Superpowers writing-plans, executing-plans,
  test-driven-development and verification-before-completion; API/interface,
  security-and-hardening and session-continuity; Ponytail full.
- Exclusions: no scheduled worker, automatic polling/provider retry, new payment
  attempt, new provider, live certification, refund/return workflow, generic
  payment framework, AUD-03 or REC-002.
- Resource mode: CONSERVATIVE; one inline implementer plus independent reviewer,
  quota/telemetry UNKNOWN.
- Tool note: the bundled `sdd-workspace` helper could not start under either
  WindowsApps Bash or Git Bash in this sandbox. The equivalent standard ignored
  workspace and ledger were created with PowerShell; product files were untouched.

### Completion checkpoint (2026-10-11)

- Observed baseline remains the same dirty REC-001/AUD-01 checkout; certified
  baseline is unchanged.
- AUD-02 provider, command/API, V35 migration, operations UI and ADR-0045 are
  implemented under TDD. Manual reconciliation creates no PaymentAttempt, performs
  no automatic provider retry and reuses saved verified evidence after local
  contention.
- Backend unit 123/123, clean SQL acceptance 50/50, frontend 327/327, typecheck,
  build and diff checks pass. Fresh V1 -> V35 and V34 -> V35 upgrade paths pass.
- Security/API review and independent re-review pass with no Critical, Important
  or Minor findings. Scheduled reconciliation and live certification remain
  unimplemented; AUD-03/REC-002 was not started.

## Open gates

- REQ-AI-003: optional release gate; live OpenAI provider smoke has no configured key/evidence and does not block graduation core.
- REQ-PAY-003, REQ-FUL-003 and REQ-NOT-001 are future scope, not active graduation backlog.
- REQ-INV-002 remains `in_progress`: Transfer is implemented; physical-return
  movement is not implemented and requires separate REQ-FUL-003 admission.

## Reconciliation state

`NEEDS_RECONCILIATION` / `INCONSISTENCIES FOUND`:

- `docs/CURRENT_BASELINE.md` and `docs/FINAL_FREEZE.md` certify HEAD `2302354`,
  while the observed repository HEAD is `3170a89`; the later source is not bound
  to fresh full acceptance evidence.
- Original approval artifacts for BR-CAT-110 / BR-CASH-105 were not found in the
  continuity sources. REQ-CAT-003 and REQ-POS-002 are backfilled from confirmed
  business rules plus current implementation evidence and remain provenance-review items.

Registry/matrix structure itself is consistent. These gaps are preserved rather
than resolved by assumption.

## REC-001 scoped evidence

- V34 fresh installation and V33 -> V34 upgrade: PASS.
- Inventory SQL integration/concurrency: 8/8 PASS; combined migration run 9/9 PASS.
- Backend domain/controller focused tests: 4/4 PASS.
- Frontend regression: 313/313 PASS; TypeScript and production build PASS.
- Impeccable detector: no findings; `git diff --check`: no whitespace errors.

## AUD-01 scoped evidence

- Backend unit: 106/106 PASS.
- Focused SQL Server acceptance: 89/89 PASS, including real deadlock 1205,
  lock-timeout 1222, rollback, replay/conflict and non-contention behavior.
- V34 fresh installation and V33 -> V34 upgrade: 1/1 PASS; no V35 migration.
- Frontend focused: 116/116 PASS; full regression: 321/321 PASS.
- TypeScript typecheck and production build: PASS; diff checks: PASS.
- Security/API review: no raw database detail, broad false-positive mapping,
  automatic retry, provider retry, authorization change, dependency or schema change.
- Independent review: three P2/P3 findings remediated and re-reviewed; no
  actionable findings remain. Unit and real SQL tests assert no `Retry-After`.

## Next exact action

The post-AUD-03 preflight and V36 candidate gate closure are already complete.
For future work, first resolve the documented admission and external-evidence
gates for REQ-FUL-003/REQ-INV-002, REQ-NOT-001, REQ-PAY-003 and REQ-AI-003;
preserve the older certified product baseline and protected SQL databases.

## AUTONOMOUS-COMPLETION-20261013 — active

User delegates completion and reversible improvements on 2026-10-13. Existing
REQ-UX-001 owns this bounded route-loading improvement. Observed HEAD b60b69f;
pre-existing dirty files: CURRENT_STATE, HISTORY, TASKS and vite.config.ts.
Certified baseline remains FINAL_FREEZE. No new business policy is inferred.
Primary workflow: Hybrid Engineering Router; support: Shoe Commerce Router,
Session Continuity, Brainstorming (design delegated by user), Ponytail full,
TDD and Verification. Official Vue Router lazy-loading guidance consulted.
Resource mode CONSERVATIVE; current quota and token costs UNKNOWN; one inline
worker, no delegation. Estimate: one small router edit plus focused/full frontend
verification and build comparison; reserve for rollback and evidence.
Acceptance: every page resolves on demand, existing paths/permissions/scroll
remain intact, all frontend tests/typecheck/build pass, initial JS decreases.
Pre-edit copies: artifacts/autonomous-completion-20261013. No Git mutations,
DB writes, external provider calls, new dependencies or baseline promotion.
Next: capture build baseline, add failing router test, implement lazy routes,
run regression/build, review diff, save evidence and exact remaining blockers.

### AUTONOMOUS-COMPLETION checkpoint — 2026-10-13 17:26 +07

Bounded REQ-UX-001 implementation VERIFIED: 24 lazy route pages and Vite-native
DEMO_API_TARGET loading. Initial host build exposed pre-existing TS2591; fixed
without a Node type dependency. Entry JS 532.02 -> 260.11 kB (gzip 152.22 ->
84.10 kB); no oversized-chunk warning. This is bundle size, not timing evidence.
Fresh full frontend tests 333/333 (30 files), typecheck and production build
exit 0; diff check exit 0. Router RED observed before edit. Two proxy tests cover
ordinary 8080 and explicit isolated 8081. Inline review found no new domain,
API, security or dependency behavior. Browser/backend/SQL not rerun this slice.
Evidence, source hashes, pre-edit copies and rollback instructions:
artifacts/autonomous-completion-20261013/README.md. No baseline promotion.
Whole-project request remains partially fulfilled: optional provider gates lack
credentials; Return and notifications lack concrete admitted business policies.
Next exact action: browser smoke the built lazy routes with the existing isolated
demo; any future business expansion must first specify unresolved policies.

Browser follow-up attempt: CUA initialization failed before access (kernel assets
path missing, OS error 3). Browser smoke remains UNVERIFIED; automated route
resolution, full frontend regression and build evidence above remain valid.

## UX proposal routing — 2026-10-13

User requests more creative UX upgrade proposals, not implementation. Primary:
Impeccable 4.1.1 shape; support Shoe Commerce Router. Read PRODUCT/DESIGN and
CatalogView; existing ledger context retained. REQ-UX-001/REQ-CAT-004/REQ-FIT-002
are context, not authorization to redefine business semantics. All new ideas
remain PROPOSED; no registry status/baseline promotion or application edits.
Observed baseline is current dirty checkout; certified baseline FINAL_FREEZE.
Resource mode CONSERVATIVE, one inline worker; quota UNKNOWN. Public Baymard
product selection research consulted. Deliver prioritized shopper/operations
concepts, distinguish existing-data UI from API/policy/media dependencies.

## UX-UPGRADE-PLAN-20261013 — planning completed

Latest user direction: accepts seven UX ideas, requests plan, then continues
planning. REQ-UX-003 planned and DEC-0013 persist the scope; no product edits.
Primary skill Writing Plans; support Shoe Commerce Router, existing Impeccable
shape/design context, Session Continuity and Ponytail. Observed baseline remains
b60b69f plus pre-existing dirty work; certified baseline FINAL_FREEZE unchanged.
Resource mode CONSERVATIVE; quota UNKNOWN; one inline author, no delegation.
Canonical brief/plan: docs/superpowers/plans/2026-10-13-shopping-experience-upgrade.md.
All seven ideas mapped to UX-01..07 with files/contracts, failure behavior,
acceptance, dependency gates and rollback. Reuse gallery and quick-size; new
fit-policy and API semantics are not silently approved. Plan self-review complete.
Next exact action for implementation: UX-01 caller/test inspection and before
copies, then failing comparison-state/render tests. No implementation in this turn.

## UX-UPGRADE execution — 2026-10-13

User authorizes implementation and economical subagents. REQ-UX-003 now active;
execute UX-01..07 in plan order, preserving all commercial boundaries. Primary
Subagent-Driven Development; support Impeccable/Ponytail/TDD/Verification.
Observed dirty checkout unchanged at admission; certified baseline FINAL_FREEZE.
Model routing: one bounded implementation worker at a time using available
GPT-6 Luna (requested economy; GPT-5.6 Terra/Luna not exposed by spawn tool).
Root owns ledger/integration and risk review. Quota UNKNOWN, CONSERVATIVE;
estimated costs uncertain, reserve final tests/build/browser/review per slice.
No git state mutations, DB/provider calls or dependencies. Exact next action:
UX-01 implementation with narrow worker context and before copies, then review.

## UX resume — 2026-10-14
REQ-UX-003 continues. UX-01 worker disappeared without final receipt: NEEDS_RECONCILIATION; files observed, not certified. Root reruns comparison checks and browser click reproduction before advancing UX-02..07. Primary Subagent-Driven Development; existing Impeccable/Ponytail/Verification instructions retained. Router/resource guidance re-read; quota UNKNOWN, CONSERVATIVE, at most one economical worker. Cost estimate uncertain; reserve full regression/build/browser/review. Certified FINAL_FREEZE unchanged; no Git/DB/provider/dependency mutations. Existing before copies retained under artifacts/ux-upgrade-20261013/ux01-before.
UX01 reconciled: 341 tests/build pass (logs + root receipt artifacts/ux-upgrade-20261013). Confirmed card height100% sibling overflow fixed by flex layout; browser comparison count/pair/filter/focus working. Remaining visual gates recorded, not complete. Worker now UX02/03; same economical model, bounded scope and before copies, root integration/browser. No baseline promotion.

## Resume 2026-10-14 evening
User requests continue. UX02/03 worker no longer live and no final receipt: reconcile observed edits, rerun full tests; not certified. UX04 root added line-specific size-recovery link with RED/GREEN. UX05 root added timestamp-only order journey; 26 render tests GREEN. Primary executing-plan/Ponytail/verification, existing instructions retained; quota UNKNOWN CONSERVATIVE. One economical bounded worker next for UX06/07; root owns review/browser/final ledger. Preserve all prior dirty changes, no Git or protected DB changes. Certified FINAL_FREEZE unchanged. Reserve integration tests/typecheck/build and browser checks; cost estimate uncertain.

## Resume 2026-10-15 — integrated verification
REQ-UX-003 remains in progress. Root reconciled all observed UX01..07 worker changes; no live workers remain. Primary executing-plan/Ponytail/verification, router read; resource mode CONSERVATIVE, quota UNKNOWN. 351/351 frontend tests PASS using serial workers and explicit 30s import/test budgets; production build including typecheck PASS; entry 274.41 kB (88.48 gzip). Actual discovery-form and transfer-status/403-refresh interactions tested. Fixed natural-language budget parsing and concurrent route test imports. Prior parallel runs timed out on cold imports; no checks skipped.
Browser acceptance BLOCKED by local MSSQL$AN service STOPPED, AN:1433 refuses connection; Start-Service fails OS permission (not auto-review). Frontend demo running port5173, backend startup failed; no protected DB fallback. Evidence and exact remaining checks: docs/UX_UPGRADE_VERIFICATION_20261015.md. Before copies preserved; no Git state mutations, no baseline promotion. Next: authorized service recovery, restart isolated demo backend, verify discovery/staff/App retry, remaining visual matrix/zoom/reduced motion/network cases. Independent implementation work exhausted; do not claim visual completion.

## Resume 2026-10-15 — live acceptance
User continues REQ-UX-003. SQL service observed RUNNING again; checking existing demo processes before starting anything. Primary verification-before-completion; support existing computer-use/session-continuity/Ponytail instructions, router re-read. Observed dirty worktree retained; FINAL_FREEZE certified baseline unchanged. Quota UNKNOWN, CONSERVATIVE, inline verification without new workers. Next: validate localhost demo discovery/staff/recovery and record only observed visual results; no Git, provider, protected DB or business changes.
Live follow-up completed: SQL blocker resolved; backend demo PID24292 port8081 running after controlled outage/restart, frontend5173 retained. Discovery inputs/clear/VI and four-width overflow checks PASS; operations task landing PASS; transfer outage clears rows/disables creation PASS; session Retry reaches login and customer returning to operations receives403 PASS; cart/PDP/cancelled-order four-width metrics PASS. No code changes, DB business mutations or tests rerun this follow-up. Screenshot and detailed evidence in docs/UX_UPGRADE_VERIFICATION_20261015.md. Next exact acceptance: actual200% zoom/reduced-motion/slow-network and remaining full staff/comparison visual matrix. Browser tooling exposes viewport but no dedicated zoom/media/network emulation; do not label those verified from CSS/source checks. REQ-UX-003 stays in_progress, prior service blocker superseded.

## Review against plan — 2026-10-15
User requests review and plan reconciliation, not implementation. Primary code-review-and-quality; support Ponytail/session continuity; mandatory router read. REQ-UX-003 remains in_progress, observed dirty worktree and certified FINAL_FREEZE kept separate. Resource mode CONSERVATIVE, quota UNKNOWN; inline static review and existing test/build receipts, no new baseline claims. Findings: comparison re-open does not revalidate cached product; order refresh403 retains previous private data/actions (pre-existing behavior, explicitly in UX05 acceptance); plan header/checklists and old verification paragraphs stale despite later updates. Next: record review in existing verification report, no application code edits.

## Project review — 2026-12-01

- Objective: audit the current project with priority on recent customer flows, AI styling, and release evidence. Context: REQ-GOV-002, REQ-UX-003, REQ-FIT-001/002, REQ-SEC-001/002, REQ-CHECKOUT-001/002, REQ-PAY-003, REQ-CONC-001. Observed: HEAD `b8eed94` plus staged legacy removal, modified source, and untracked styling code. Historical certified reference: `docs/FINAL_FREEZE.md`. No certification promotion.
- Routing: code-review-and-quality (`8F3CABCA581B`) primary, shoe-commerce-skill-router (`F0B91A40E6F5`) and Ponytail full (`46A57E26A263`) supporting. Conservative, single agent, quota unknown. Scope excludes application edits, Git mutations, provider calls, and writes to existing databases. Next: collect independent test/build receipts and trace the highest-impact findings to their call sites.
- Review evidence: frontend 401/401 (34 files), typecheck and production build passed using bundled Node 24.22.3. Two temporary mounted Vue probes reproduced stale pickup quotes after switching to delivery and a styling upload after close during compression, both with mocked APIs. Probes were removed. Source review also found missing external image disclosure/consent and divergent upload limits (5 MB UI, 2 MiB backend). Docker Compose configuration validated with a disposable placeholder password. Docker engine unavailable. SQL acceptance validation failed at the expected isolated datasource gate. Browser and live providers were not run.
- Final verification: Java 25.0.4 `mvn -o -B -DargLine=-javaagent:<cached Mockito 5.23.0 jar> package` passed 138/138 and produced `backend/target/shoe-commerce-2.0.0-SNAPSHOT.jar` at 08:58 +07. The first sandboxed run was blocked by self-attach/loopback. Approved offline rerun used local mocks only. Backend XML evidence is in `backend/target/surefire-reports`. Frontend build transformed 112 modules. Both Git diff checks passed.
- Next exact action for remediation: bind each quote response to fulfillment type/destination as well as cart/account and add the reproduced regression check. Before enabling styling AI, require explicit upload confirmation with provider disclosure, prevent a closed request from sending, and align upload limits. Reconcile observed release metadata and rerun isolated SQL/browser acceptance before certifying this checkout. Legacy sibling was confirmed locally; 124 staged legacy removals were already present. No application edits or Git mutations were made during review.

## Bug remediation and independent shopper review — 2026-12-01

- Objective: fix confirmed checkout and styling regressions, clarify the release baseline, and collect independent shopper sessions with visual and interaction evidence. Scope: REQ-CHECKOUT-002, REQ-FIT-002 context, REQ-UX-003, and REQ-GOV-002. Observed HEAD `b8eed94` with user-owned changes and staged legacy removal. Historical certification remains `docs/FINAL_FREEZE.md`.
- Routing: debugging-and-error-recovery (`67CE2C9442DA`) primary with Ponytail (`46A57E26A263`), code-review-and-quality (`8F3CABCA581B`), manual QA (`F108251030C7`), and shoe-commerce-skill-router (`F0B91A40E6F5`). Conservative with unknown quota and a bounded independent reviewer at a time. Estimate: two local fix slices and two shopper sessions, with reserve for full tests, build and evidence reconciliation. User authorizes subagents and exploratory shopping. Use disposable data and simulated payment where needed. Preserve pre-existing changes and stage state. Next: run regression checks and establish an isolated browser environment.
- Research decision: adapt existing Vue view state and request helper. Vue watcher ownership supports invalidating quotes when fulfillment changes (https://vuejs.org/guide/essentials/watchers.html#side-effect-cleanup). Keep a snapshot of the quote inputs and the server's existing order check. Reuse native AbortController and canvas re-encoding (https://dom.spec.whatwg.org/#interface-abortsignal and https://html.spec.whatwg.org/multipage/canvas.html#dom-canvas-toblob) to confirm upload, cancel during preparation/token acquisition/request, and avoid sending the original when encoding fails. No new dependency, migration, or pricing/policy change. Two retained checkout regression tests reproduced both late success and late failure before implementation.
- Implementation and technical verification: CartView owns each quote by cart, account/session, fulfillment method, and delivery destination. FitAssistant previews the photo locally, discloses external processing, requires a send action, limits source and encoded files to 2 MiB, and aborts if closed. API cancellation reaches token acquisition and the POST. Configuration stays disabled by default. Baseline document now points separately to historical certification and current checkout evidence. Frontend 406/406 and production build passed. Browser regression on isolated real demo passed both cases (HTTP 201 late quote hidden and no POST after closing during actual file preparation). Logs and screenshots in `artifacts/shopper-review-20261201/`.
- Environment recovery: built JAR was updated by concurrent packaging and transient demo requests failed. Rebuilt and restarted from `backend/target/shopper-demo-run.jar`, a dedicated copy. The initial 138/138 unit result is retained. The independent integration phase uses `shoe_commerce_acceptance_20261201`; shopper sessions use `shoe_commerce_shopper_20261201`. Both databases were created for this request.
- Acceptance passed on 2026-12-01 at 09:18 +07: `mvn -o -B -DargLine=<local JDBC auth path> -Pacceptance validate failsafe:integration-test failsafe:verify` ran 254/254 on the isolated SQL Server database, including fresh/upgrade V36. All Git diff checks passed. Shopper 1 completed a registered mobile delivery order and confirmed simulated payment. Shopper 2 is in a fresh desktop browser context. Current report: `artifacts/shopper-review-20261201/REPORT.md`.
- Independent shopper review complete. Mobile shopper: interest 8/10 -> 6/10 -> 8/10, placed and paid simulated delivery order `SC-12CA0015` (1.421.000 VND). Desktop shopper: 5/10 -> 7/10 -> 4/10 -> 5/10, confirmed a pickup quote for Lite Runner EU41 (1.290.000 VND), stopped before order on shared demo imagery and limited fit evidence. Both saw missing pickup addresses. Separate screenshots, logs and findings linked from `artifacts/shopper-review-20261201/REPORT.md`. No Git staging/committing, no real payment/AI provider calls, and no certification promotion.

## Storefront improvement proposals — 2026-12-01

- Objective: propose storefront improvements from both observed shopper journeys and capture image-generation fallback preference. Context: REQ-UX-003, REQ-CAT-004, REQ-FIT-002, REQ-CHECKOUT-002/003. Observed HEAD `b8eed94` with verified remediation and shopper evidence in `artifacts/shopper-review-20261201/REPORT.md`; historical certification remains `docs/FINAL_FREEZE.md`. All improvements are PROPOSED. Routing: Shoe Commerce Router (`F0B91A40E6F5`) with Impeccable 4.1.1 (`9D124382509E`) for planning. Conservative, single agent, quota unknown. UX evidence supplemented with Baymard shipping research, and Gemini image capabilities checked against official Google docs.
- User preference for future image tasks: when the first generator cannot produce an image that meets the brief and matches or exceeds reference quality, try Gemini using the same approved reference and grade both against the same product-fidelity/quality criteria. Treat generated media as drafts pending manual approval, with real SKU imagery preferred when available. Gemini fallback is for offline asset preparation and does not change the storefront styling provider or publication flow. No image generation or UI implementation in this proposal. Next: choose a slice after user approval, starting with early search access and existing Order price breakdown, or prepare a two-SKU reference-asset pilot if suitable originals are available.

## Approved storefront improvement implementation — 2026-12-01

- User approved the proposed rollout. Deliver early storefront search, localized campaign copy, and authoritative order price detail first. Context: REQ-UX-003, REQ-CAT-004, REQ-FIT-002, REQ-CHECKOUT-002/003. Observed `b8eed94` and user-owned dirty state; certified reference `docs/FINAL_FREEZE.md`. Routing: Impeccable 4.1.1, Ponytail full, router. Research decision: move the existing search and keyboard interaction intact, use approved clean product media with translated campaign labels, and reuse server-owned order snapshots. Baymard shipping research and Google Gemini image docs were verified during proposal. No new data claims. Public guest estimate is governed by proposed ADR-0043 and depends on a public contract/security decision. Next: implement admitted frontend changes, verify available pickup/media data and run regressions and browser smoke.

### Storefront continuation and acceptance — 2026-12-01

- User explicitly accepted public geography and pre-offer delivery estimation with 20 POSTs/minute per IP. ADR-0043 is accepted and `docs/API/COMMERCE.md` records the wire contract. Estimate is read-only and separate from quote/checkout. Search leads the storefront on mobile and desktop. Campaign copy is localized as HTML over already approved local artwork. Verified fit evidence sits near variant selection. The cart, order details and payment result reuse stored order totals.
- Backend acceptance `mvn -o -B -DargLine=<Mockito agent and JDBC auth path> verify -Pacceptance` exited 0 on `shoe_commerce_storefront_qa_20261201`, 138/138 units and 255/255 SQL integration. Guest HTTP coverage verifies CSRF, 20/minute, no persisted commerce effects and authenticated repricing. Chromium on isolated backend confirmed keyboard search, no horizontal overflow at 390 and 1440, guest 1.570.000 VND before offers (80.000 shipping), and order 1.421.000 VND after 149.000 discount with matching details. Logs/screenshots: `artifacts/shopper-review-20261201/upgrade-*`. Deployment behind a reverse proxy needs trusted peer-IP restoration for per-client rate enforcement.
- Review found no approved Lite Runner or Form Trainer source photos and no verified pickup address or directions in the model or existing catalog. Image pilot and pickup details require those source inputs. Gemini fallback is reserved for approved-reference assets if the first output fails fidelity review. Current technical review does not promote historical certification.
- Final frontend receipt after the keyboard-accessible delivery disclosure adjustment: 409/409 tests in 34 files, `vue-tsc -b` plus Vite production build exit 0 at 13:59 +07. Receipts: `upgrade-frontend-final.log`, `upgrade-build-final.log`, `upgrade-browser-final.log` in the reviewed artifacts directory.

## Demo storefront evidence completion — 2026-12-01

- User confirms the storefront is an academic simulation and delegates demo imagery, size data, and pickup addresses. Scope REQ-CAT-004, REQ-FIT-002 and REQ-UX-003. Observed checkout has prior verified improvements; certified reference remains `docs/FINAL_FREEZE.md`. Routing: imagegen (`706D4D96E1D5`) and Ponytail full. Conservative, single reviewer, quota unknown. Generate independent product mockups and reference-guided detail angles. Reuse the demo catalog seed, gallery and fit fixtures. Keep illustrative pickup directions on the two immutable demo UUIDs as presentation-only fixtures. The backend continues to authorize and select eligible pickup locations. No schema or API change. Next: connect assets and data, verify frontend, backend demo seeding and buyer flow.
- Completed: registered distinct ImageGen side and top/outsole views with two 640px listing WebPs, simulated regular/wide EU 39–42 fit fixtures, and localized pickup directions for the demo sales floor and stockroom. Chromium screenshots revealed mobile outsole cropping; full-gallery containment now preserves the image. 410/410 frontend tests, production typecheck/build, 138/138 backend units and 2/2 targeted isolated SQL demo-seeding tests passed. At 14:13 +07, Chromium passed desktop search and both 390px galleries, then created a demo pickup order and verified stockroom Gate B directions in order tracking. Evidence and the observed existing Training/road-running copy ambiguity are in `artifacts/shopper-review-20261201/REPORT.md` and `demo-finish-*`. The checkout smoke stops at tracking and the historical certification remains unchanged.

## Demo classification, campaign art and AI review — 2026-12-01

- User delegates classification according to catalog evidence, requests a Google Gemini campaign image with an independent comparison and a review of the project’s AI integrations. REQ-CAT-004, REQ-UX-003, REQ-AI-001/002/003, REQ-FIT-001/002. Dirty checkout evidence above; `docs/FINAL_FREEZE.md` is the historical certified baseline. ImageGen primary for image review, router, code review and Ponytail full supporting. Conservative, quota unknown. Only synthetic SKU photos sent to Gemini. Compare drafts before choosing a recommendation; no publication or storefront provider changes. Align Form Trainer’s demo category with existing ROAD_RUNNING/ROAD_TRACK evidence, then verify seed and review AI boundaries.
- Completed: 138 unit and 2 isolated SQL integration tests passed. The restart regression restores Running on a stale Training demo row and preserves the existing running evidence. Gemini web rendered variants A/B for the Lite Runner, Form Trainer and Daily Canvas brief and both were visually compared with the saved ImageGen draft. Gemini originals are accessible in the private conversation; browser downloads did not return local files. ImageGen retains the clearest SKU markers, Gemini B is the preferred Gemini version. Review and outstanding styling provider approval and smoke evidence are documented in `docs/AI_INTEGRATION_REVIEW_20261201.md`.

## Proposed next storefront and AI rollout — 2026-12-01

- Planning only. REQ-UX-003, REQ-AI-001/002/003 and REQ-FIT-001/002. Shoe Commerce router with planning guidance, conservative, quota unknown. Current evidence is the AI integration review above; `docs/FINAL_FREEZE.md` remains the historical baseline. Proposed first slice is a responsive demo HOME banner using the reviewed ImageGen composition, existing draft/publish workflow and explicit media key across frontend, API and SQL constraint. Second slice is styling availability before upload and provider-off/error coverage. Live manager and styling smoke follows as separate optional checks; styling requires a decision on synthetic-only audience, provider/retention and usage limits before activation. No implementation, publication or external calls in this proposal.

## Approved demo HOME and styling availability trial — 2026-12-01

- User approves the proposed first delivery: REQ-UX-003, REQ-FIT-002, REQ-AI-001. Router, API and Interface Design and Ponytail full. Conservative, solo, quota unknown. Current working tree and historical FINAL_FREEZE are separate. Use the fixed HOME media allowlist and existing manager revision flow. Public read-only styling capability returns a boolean from local configuration and Vue hides the upload path on unknown or false. Next: apply V37 to isolated SQL, test the real manager and shopper paths at desktop/mobile, retain screenshots. Live AI is the separate optional phase and remains disabled in this trial.
- Completed: `THREE_WAYS_HOME` is exposed through the curated media allowlist and V37, with a full image on desktop and three locally bundled, labelled crops on mobile. Chromium with isolated database `shoe_commerce_banner_trial_20261201` verified manager-only draft preview before publication, confirmed UI publication, public English at 1440 px and Vietnamese at 390 px, three collection links and keyboard navigation to Lite Runner. Styling capability returned HTTP 200/no-store/false, guest applied EU 40 and added to cart, and the synthetic A4 fixture returned EU 40 with zero styling uploads. Typecheck/build, 412 frontend tests, 138 backend unit tests and 6 targeted SQL integration tests passed. V37 was exercised as an upgrade and on fresh demo SQL. Receipts and screenshots live in `artifacts/shopper-review-20261201/home-trial-*`. Both external AI adapters stayed disabled and live-provider evidence is pending as a separate optional phase.

## Styling image ingress hardening and campaign navigation — 2026-12-01

- User requests an image-only AI upload boundary and limits against abuse. REQ-AI-001, REQ-FIT-002, REQ-UX-003. Router, security-and-hardening and Ponytail full. Conservative, solo, quota unknown. Source baseline is the isolated HOME trial above; historical FINAL_FREEZE is separate. Switch customer styling POST from multipart/query to one bounded raw JPEG/PNG, normalize image pixels before model processing, reuse the bounded throttler for peer/global limits, and show a collection shortcut and visible use cases on the existing demo banner. Scope excludes enabling providers or changing manager copy/intent contracts. Next: exercise the HTTP boundary, image normalization, rate limits and customer navigation locally.
- Completed at 15:04 +07. Raw JPEG/PNG only, 2 MiB, max 2048 px per axis, regenerated JPEG max 768 px for the adapter, 5/minute per peer and 30/minute per instance, two in-flight checks. Invalid image bytes are rejected even with provider disabled and known-length overflow at the cap returns the configured HTTP 400 after the bounded read. 141 backend tests and 414 frontend tests passed, along with production build. Chromium plus isolated SQL demo verified 415 for JSON/multipart, 403 without CSRF, 400 for query/over-limit/mislabeled bytes, valid JPEG unavailable with provider off, and 429 plus Retry-After on request 6. The 390px banner shortcut focused the next curated collection via keyboard with no horizontal overflow. See `artifacts/shopper-review-20261201/styling-ingress-*` and `docs/API/COMMERCE.md` for evidence and wire changes.

## A4 result visual hierarchy — 2026-12-01

- User requests less dense, more scannable A4 success screen. REQ-FIT-001/002, REQ-UX-003. Shoe Commerce router, Impeccable 4.1.1 distill and Ponytail full. Observed checkout includes image ingress trial above. FINAL_FREEZE remains historical. Conservative, solo, quota unknown. Prior screenshot showed duplicated caveats and photo quality ahead of the size action. Elevate the suggested EU size, keep a short estimate caveat and move photo quality and sizing rationale into a collapsed native disclosure. Retain explicit selection, alternative size and stock/width warnings. Next: exercise the local A4 fixture in Chromium and verify frontend tests/build.
- Completed: bilingual A4 success view uses a prominent suggested size, one subdued fit note, a primary selection button and a quieter alternative. Native details contain the photo quality and explanation. Chromium used the included A4 fixture against the local demo backend in Vietnamese at 390px and English at 1440px. Both returned EU 40, supported keyboard disclosure and explicit size selection. Mobile did not overflow at 320px. Measured contrast 5.35 for the size and 6.42 for the note. Frontend 414/414, production build, and Impeccable detector passed. Evidence: `artifacts/shopper-review-20261201/a4-result-*`.

## Live styling inference trial — 2026-12-01

- User requests a real provider trial and permits a temporary local Codex or Antigravity path. REQ-AI-001 and related optional live provider evidence (manager REQ-AI-003 is separate). Router, conservative, no delegated repository edits, quota unknown. Previous A4 evidence used the actual local Java API, not external inference. No matching provider key found in current process/user/machine environment and direct DeepSeek model listing returned HTTP 401. Codex CLI reports a signed-in account. Exercise one synthetic image through an isolated demo JVM and one loopback bridge to the documented ephemeral Codex CLI. The bridge token and test activation exist only in the child process. Do not modify global MCP settings, use user images or promote release readiness. Next: collect provider and API behavior and report separately from direct DeepSeek coverage.
- Completed: one real authenticated Codex CLI inference through the temporary loopback adapter. For synthetic denim outfit and Form Trainer, Spring POST returned HTTP 200/ANALYZED, `MEDIUM`, three reasons and two live demo-catalog suggestions (Studio Low and Daily Canvas). Provider received a backend-normalized 44,458-byte JPEG. Measured CLI round trip 13,528 ms under a trial-only 95-second adapter timeout, compared with the normal 10-second default. No permanent provider or MCP configuration was changed. Direct DeepSeek inference remains unverified without a dedicated API key. Evidence: `artifacts/shopper-review-20261201/styling-real-codex-report.json`.

## Proposed styling latency optimization — 2026-12-01

- User requests a proposal after the live Codex CLI trial. REQ-AI-001 and REQ-UX-003. Router and source verification, conservative, no implementation or provider traffic. Observed evidence is one 13.528-second CLI round trip through a bridge. Direct provider baseline is pending credentials and historical FINAL_FREEZE remains separate. Proposed next slice: instrument the visible end-to-end path and server stages with timings only, establish a direct DeepSeek Flash baseline, and compare non-thinking vision on paired synthetic fixtures. Test low visual detail and shorter output separately if warranted. Preserve request validation, rate limits, and result quality. Initial proposed acceptance targets are p50 ≤4s and p95 ≤8s end-to-end with valid responses and graceful timeouts. Next: implement instrumentation and run direct benchmark once approved and configured.

## Approved styling timing and thinking trial — 2026-12-01

- User approves the proposed first slice. REQ-AI-001/REQ-UX-003, router/Ponytail full, conservative, quota unknown. Codex 13.528s is existing bridge evidence; historical FINAL_FREEZE is separate. Instrument browser and backend with timing and outcome only. Add opt-in DeepSeek Flash non-thinking trial flag while keeping the 10s timeout and validated image/response contract. No credential in process/user/machine environment at startup. Next: verify both wire variants, browser timing and 10s timeout with a controllable localhost provider, then report the direct-provider block and preserve a runnable demo probe.
- Verified 2026-12-02. Backend 142/142, frontend 414/414, and typecheck/production build pass. Adapter contract tests capture both default and disabled thinking payloads. Chromium and isolated SQL with localhost upstream validate two accepted VI/EN mock responses at 604/319 ms and provider timeout at 10,005 ms (browser total 10,118 ms) with usual-size fallback. Timing-only receipts in `artifacts/shopper-review-20261201/styling-timing-mock-report.json`. Direct DeepSeek readiness remains blocked: key absent in process/user/machine scopes and unauthenticated official model endpoint returns 401. `verify-styling-timing.mjs` has separate baseline/non-thinking pilot modes for the same images. No live performance targets claimed.

## Temporary ChatGPT comparison on the demo — 2026-12-02

- User approves temporarily using Gemini or ChatGPT before returning to DeepSeek. REQ-AI-001/REQ-UX-003. Router, conservative, zero workers, unknown quota. Signup-free local Codex CLI authenticated via ChatGPT is available. No matching API key is present in current environment scopes. Reuse the two-source chromium timing probe and a one-process HTTP bridge with a two-call cap. Run the isolated demo JVM with an 18-second trial-only timeout within the 20-second browser HTTP timeout. Match the two samples from the earlier mock probe, then assess observed content, elapsed time, and the server-authorized candidate product IDs. No production configuration or public release status changes.
- Completed: both 18s trials time out. Two fresh isolated Chromium trials with 45s backend/50s browser trial caps, CLI `low`, and CLI JSON Schema returned ANALYZED (20.206s VI and 19.281s EN from submit to DOM). Model matched major outfit cues. EN cited the photographed grey shoe when explaining Form Trainer, and VI LOW differed from the historical MEDIUM on the same synthetic denim case. Candidate IDs stayed in catalogue. Artifacts `styling-timing-chatgpt-report.json` and `styling-timing-chatgpt-relaxed-report.json`. Demo bridge and servers shut down. No switch of the default provider or inference about direct DeepSeek latency.

## Faster ChatGPT model trial — 2026-12-02

- User requests a faster image-capable model and lower reasoning. REQ-AI-001/REQ-UX-003. Router, conservative, zero workers and quota unknown. Local CLI lists GPT-5.4 mini with image input. Official model docs list `none`; verify its actual acceptance through the signed-in CLI transport. Compare the same two synthetic fixtures, Form Trainer, VI/EN and the same temporary timeout budgets against 20.206s VI and 19.281s EN. Isolate configuration to the test runner and verify results before interpreting any speed-up.
- Completed: GPT-5.4 mini was rejected through the signed-in transport at `none` and `low`, and the authenticated online catalogue listed only GPT-5.6 Luna among the checked small-image candidates. Luna `low` completed two paired browser trials: 17.777s VI and 22.388s EN, down 2.429s and up 3.107s respectively. Suggested IDs valid, but the English result still reasoned from the pictured grey shoes rather than the viewed Form Trainer. No consistent speed-up, neither trial met the 8s target, no default provider change. See `styling-timing-chatgpt-fast-*` artifacts.

## Gemini comparison before revising the styling prompt — 2026-12-02

- User requests a Gemini trial on the existing prompt. REQ-AI-001/REQ-UX-003. Router and conservative resource mode, quota unknown, no workers. Observed Luna baseline 17.777s VI and 22.388s EN. Try the existing Gemini session or authenticated API path with the same two synthetic fixtures and Form Trainer context. Keep benchmark evidence separate from release acceptance. Two model calls planned.
- Completed: Gemini Web temporary chats, 4 Hydrogen at the UI's Low thinking setting. Existing request text captured from the demo for the two original image fixtures. VI produced parseable JSON by the ~16s observation, HIGH and valid Daily Canvas/Court Classic IDs. EN had no response by 63.2s, and a controlled visible-tab retry had none by 54.7s. Web send-to-observation metric is distinct from Luna storefront submit-to-DOM. No configured Gemini API key found, no direct API or release acceptance. Prompt and application code unchanged. Details in docs/AI_INTEGRATION_REVIEW_20261201.md.

## Styling prompt A/B with fixed model — 2026-12-02

- REQ-AI-001/REQ-UX-003. Router, debugging-and-error-recovery and Ponytail full. Quota unknown, conservative, no workers. Existing Luna run places 98–99% of measured duration inside the provider stage, including the local CLI. Compare the current prompt to shorter answer limits and explicit selectedShoe grounding in four demo requests. Keep model/effort, JPEG, context, schema and timeouts fixed. No provider/config or acceptance state change. Next: run Chromium A/B and review response quality, output size and timing before deciding whether to carry forward.
- A/B completed with Chromium, isolated SQL and signed-in Luna low. VI 26.291s → 21.294s, EN 17.409s → 14.268s; same normalized JPEG byte sizes within each pair, HTTP 200/ANALYZED four times, same compatibility within each pair and valid output lengths/candidate IDs. Target of 8s missed; short prompt remains trial-only. Added existing usual-size action to the styling loading state. Mounted regression verifies AbortSignal and late-result suppression; 45 focused frontend tests and typecheck passed. Evidence: styling-timing-chatgpt-prompt-ab-gpt-5.6-luna-low-report.json.
- Final frontend verification after the loading-state change: 415/415 tests passed across 34 files.

## Shopping options and AI waiting experience — 2026-12-02

- REQ-UX-003/REQ-AI-001. Router and Impeccable, conservative, no workers or provider calls. Current source supports instant lookbook presets, usual-size assistance, model comparison and a guest delivery estimate. During analysis, choosing usual size cancels the browser wait. Proposal for review: show one optional instant lookbook suggestion within the wait state, let the customer explore the other presets while waiting, and show a result-ready action without scrolling or transferring focus. On failure, keep the local suggestions and offer retry. No implementation or acceptance change in this design reply.

## Quick outfit card while AI runs — 2026-12-03

- User approves the 2026-12-02 waiting experience proposal. REQ-UX-003/REQ-AI-001. Router, Impeccable and Ponytail full, conservative, no workers or live provider calls. Baseline shows spinner and usual-size action, then moves focus when analysis ends. Reuse the three product lookbook presets with one visible tip, preserve the card through completion and failure, and let the customer reveal or retry explicitly. Verify local mocked success, failure and cancellation. Release acceptance remains unchanged.
- Implemented with existing preset data, short bilingual choice labels, manual result reveal and retry beside the persistent card. Chromium mock-wait passed at 390px VI and 1280px EN, verified selected preset and keyboard focus persist when results arrive, and verified timeout keeps the card and reopens the upload on retry. Inspected both screenshots after a compact-copy pass. Frontend 416/416 and production build passed. Evidence: artifacts/shopper-review-20261201/styling-timing-mock-wait-report.json. Timing now measures submit until the result action appears, before intentional reveal.

## Photo-led outfit preview while waiting — 2026-12-03

- REQ-UX-003/REQ-AI-001. Router, Impeccable, Ponytail and ImageGen. Conservative, quota unknown, no workers. Baseline quick-look card has swatches and localized tips. Reuse two reviewed campaign crops for denim and sportswear and generate one complementary chinos scene. Serve illustrations as local static assets only. Verify images and responsive mock success/timeout, keeping keyboard focus in the preview.
- Completed: photo replaces swatches and occupies the first column beside one localized tip. Denim and sports images reuse local campaign crops; built-in ImageGen generated the 400×600 chinos illustration, documented with the final prompt. Each asset is 48–52 KB in decimal units. Chromium mock-wait passed at 390/1280px, including default sports scene, photo switching, decoding, focus retention, explicit reveal and timeout retry. Inspected final screenshots `styling-wait-photo-vi-VN.png` and `styling-wait-photo-en.png`. Frontend 416/416 and final production build passed.

## Two independent shopper retests — 2026-12-03

- REQ-UX-003/REQ-AI-001. Router and sneaker-store user-flow QA. User explicitly requests the two shopper agents to retest. Conservative, no real provider calls, two independent browser contexts on one loopback demo. Observe buyer motivation, friction, waiting imagery, and cart/checkout as feasible. Use synthetic data and report actual browser traces distinctly from purchaser opinion or provider quality.
- Completed with both independent browser agents and a 320px verification. Style: Court Classic EU40, 8/10 at PDP to 9/10 with the estimate, three preset images used during 5.18s mock wait; demo payment persisted as SUCCEEDED/PAID at 1,341,000 VND, callback UI unverified due trial port mismatch. Value: Lite Runner EU41, 8/10, guest 80,000 VND delivery, demo pickup pending order at 1,290,000 VND; no user cancellation action. Both saw fulfillment state lost at login/registration. Reports are linked from docs/AI_INTEGRATION_REVIEW_20261201.md. No production source or release acceptance changes.

## Full-outfit illustrations for quick styling — 2026-12-03

- REQ-UX-003/REQ-AI-001. Router, Impeccable, Ponytail and ImageGen. Conservative, quota unknown, no workers. User asks for posed rather than action imagery for casual fabric shoes, with tops visibly included. Replace only the three quick-wait illustrations with head-to-shoes fashion poses and short top-plus-bottom tips. Keep actual product intended-use evidence and label imagery as styling. Verify image framing, static loading and viewport behavior with the existing mock runner.
- Completed with three 400×600 stationary full-outfit illustrations (53–65 KB) and matching EN/VI tips covering tops. The sporty scene shows an everyday jacket, tee, joggers and fabric sneakers in a courtyard. Chromium 390/1280px mock-wait passed all image switches, focus checks and timeout recovery; inspected final screenshots. Frontend 416/416 and production build passed. Prompts are recorded in frontend/public/products/README.md, screenshots in artifacts/shopper-review-20261201/styling-wait-posed-*.png.

## Outfit slideshow during AI processing — 2026-12-03

- REQ-UX-003/REQ-AI-001. Router, Impeccable and Ponytail. User requests moving outfit images while analysis runs. Reuse the three reviewed local illustrations. Rotate every three seconds while visible, with pause and manual selection, reduce-motion default paused, stop when analysis settles, preserve the final slide and explicit AI result reveal. Verify with mocked browser response and frontend regression checks.
- Completed. Slider rotates existing outfit images every 3 seconds only while visible, pauses on explicit control or preset focus/selection, defaults to paused with reduced motion, and stops when the request settles or the user leaves the card. In Chromium mock-wait, mobile autoplay advanced during analysis, desktop reduced motion retained its first slide, and timeout exercised pause/resume, focus retention and retry. Frontend 416/416 and build passed; follow-up mounted test at 12/12 confirms analysis settlement stops a resumed slideshow. Evidence: styling-wait-slideshow-mobile.png and styling-timing-mock-wait-report.json.

## Independent shopper review of slideshow — 2026-12-03

- REQ-UX-003/REQ-AI-001. Router and sneaker-store QA. User explicitly requests a new agent. One independent, time-pressed shopper on local demo, simulated outfit analysis at approximately five seconds, with reproducible browser evidence, purchase intent and prioritized findings. Review scope only, no production edits.
- Completed: new shopper reviewed actual Chromium mobile demo. Daily Canvas had 8/10 purchase intent but no photo entry. Root verified the same product returns HTTP 200/ANALYZED directly with the local AI mock, showing the UI is gated by size profile. Form Trainer auto advanced at 3.059s, retained selected slide/focus after the 5.531s mock result and made it to guest cart EU40 at 1,490,000 VND (interest 6→6.5/10). No order/payment or production application edits. Reports at docs/AI_INTEGRATION_REVIEW_20261201.md and slideshow-independent-report.md.

## Direct outfit entry from the product lookbook — 2026-12-03

- REQ-UX-003/REQ-AI-001. Router, Impeccable and Ponytail. User approves the independent review recommendation. Gate the lookbook photo action by server styling availability, mount one assistant per product and let styling work independently of A4 fitting support. Preserve size guidance for supported models, standard size selection for other models, and test Daily Canvas with demo AI.
- Completed: direct lookbook button appears when styling is available. One assistant handles both flows. Daily Canvas on Chromium 390px opened and closed the uploader with focus restored to the button, returned ANALYZED on a synthetic photo with mock AI, and sent focus to the product size selector from the result. Form Trainer's original sizing/AI entry, reduced motion and timeout passed in the same mock run. Frontend 417/417, typecheck and build passed. Evidence: daily-canvas-outfit-entry-mobile.png and styling-timing-mock-wait-report.json.

## Independent review of remediation Wave 1 — 2026-12-03

- Objective: independently review fixes claimed for attached findings #1–#12; requirement IDs unavailable. Observed checkout: dirty worktree at HEAD b8eed94b7f0c501a9a9520e5b1982a9ef3c4d227; certified baseline remains docs/FINAL_FREEZE.md and is not promoted. Reported fix set is narrower than the full worktree diff.
- Active skills: shoe-commerce-skill-router, code-review-and-quality, security-and-hardening, ponytail 4.8.4. Resource mode: conservative; quota UNKNOWN; three explicitly requested read-only reviewers.
- Findings: P1 nested REQUIRES_NEW still occurs inside transactional cart quote/checkout; P1 VNPAY failed outcomes can persist blank or zero transaction references into unique indexes; P1 logout clears local auth before server confirmation. P2 scoped staff listing returns all target assignments; P2 native forwarded-header trust has no proxy allowlist and multipart total cap remains 5MB; P2 simultaneous cold CSRF requests can race; P2 delivery-area edits do not invalidate the saved rejected snapshot.
- Other reviewed claims: no confirmed timezone defect on normal main startup; inventory lock ordering, preferred-location lock scope, storefront global promotion usage filtering, and online amount caps looked consistent. The exact multi-SKU transfer-versus-checkout integration race is not covered by the inspected test suite.
- Evidence boundary: three independent static reviewers plus source/diff inspection; no tests or runtime checks were run. Prior agent-reported test results were not rerun or independently certified.
- Next action: review complete; no application fixes made. If continuing remediation, address the three P1 findings first, then P2s; add targeted regression coverage for connection-pool saturation, failed VNPAY retry IDs, logout failure, and concurrent CSRF fetches.
- Exclusions: unrelated dirty changes (including staged legacy deletions), findings #13–#20, runtime verification, and release certification.
## Proposed Wave 1 follow-up — 2026-12-03

- Objective: propose remediation order and acceptance gates for the independent Wave 1 review. REQ-CHECKOUT-002/003, ADR-0021 and ADR-0030 apply. Observed HEAD b8eed94b7f0c501a9a9520e5b1982a9ef3c4d227; certified snapshot remains docs/FINAL_FREEZE.md. Router SHA256 F0B91A40E6F5374EB7C836FA0C263F1921A8B4D9A7B5386EB33DA78D0E4C1266 and Ponytail 4.8.4 SHA256 46A57E26A2632E7FA40EAE6A3CF3011CCDC4D8DB19D8F8617907D6B5DEEF055E; conservative, one agent, quota UNKNOWN.
- PROPOSED: preserve lazy expiry before checkout/POS write transactions and trace remaining payment/cancellation nesting; normalize absent VNPAY IDs; make logout confirmation recoverable; then address CSRF, exact Location visibility, proxy trust, multipart body and rejected delivery-area edits. Use focused regressions and isolated SQL Server integration before closing Wave 1. No implementation or tests in this planning request. Next action if requested: trace entry points for transaction boundaries and VNPAY result persistence, then start P1 fixes.

## Wave 1 follow-up implementation — 2026-12-03

- Scope: approved Wave 1 P1/P2 findings, REQ-CHECKOUT-002/003 and ADR-0021/0026/0030. Observed HEAD b8eed94b7f0c501a9a9520e5b1982a9ef3c4d227 with independent working-tree changes. Historical certification remains in docs/FINAL_FREEZE.md.
- Routing: shoe-commerce-skill-router, Ponytail full 4.8.4, reuse-first-research. Conservative mode, one agent, quota UNKNOWN. ADAPT the checkout expiry service and Spring TransactionTemplate already used in payment reconciliation. Preserve per-order expiry, financial replay fences and lock order. See https://docs.spring.io/spring-framework/reference/7.0/data-access/transaction/programmatic.html for callback transaction boundaries.
- Implemented: preflight expiry and payment correlation for the reviewed paths, null placeholders for VNPAY IDs, recoverable logout, shared CSRF fetch, rejection reset on delivery-area edits, scoped staff assignment visibility, and explicit Nginx proxy trust with a 6 MB multipart request cap.
- Isolated SQL first run exposed a stale Hibernate balance before the checkout lock, a detached reconciliation Location in audit, and two transfer test fixtures that assumed dispatch creates a destination balance. Fixed source and aligned the fixtures with approved receive behavior. Added concurrency regressions for a two-connection pool with an expired hold and transfer racing a multi-SKU checkout.
- Frontend 438/438 and production build passed. Re-ran the cart flow file after adding the delivery-area assertion, 120/120 passed. Compose config and git diff --check passed. Final SQL and unit results follow below.
- Final evidence: Maven backend unit 150/150; SQL Server isolated integration 106/106 across the final run per suite (inventory 7, checkout 37, VNPAY 46 in backend/target/wave1-acceptance-rerun.log; POS 16 in backend/target/wave1-pos-rerun.log). The combined log has one earlier POS failure from a fixed-clock fixture with a zero-length pricing window. Fixed the fixture and reran the whole POS suite. SQL databases shoe_wave1_20261203_8d0a59, shoe_wave1_20261203_35a7c2 and shoe_wave1_pos_20261203_8804bd are dedicated test databases. Maven used offline dependencies, the acceptance profile, and the cached Mockito agent. All 37 Flyway migrations applied to the fresh test databases.
- Read-only audit of the configured local default database shoe_commerce found zero blank/all-zero saved provider transaction IDs in both VNPAY payment attempts and Void attempts. No data migration was added on that evidence.
- Outstanding acceptance: live Nginx forwarded-header and 5 MiB multipart upload smoke tests. Compose configuration validates, but Docker Desktop's Linux daemon did not become reachable and no standalone Nginx executable was available. Do not close Wave 1 release acceptance or select Wave 2 until the proxy smoke tests run.

## Wave 1 follow-up review — 2026-12-03

- Objective: recheck the Wave 1 P1/P2 repair in the dirty checkout at HEAD b8eed94b7f0c501a9a9520e5b1982a9ef3c4d227. Scope REQ-CHECKOUT-002/003, ADR-0021/0026/0030/0045. Router F0B91A40E6F5, Ponytail 4.8.4 46A57E26A263, code review; conservative, one agent, quota UNKNOWN. Historical certification remains attributed to docs/FINAL_FREEZE.md.
- Read-only code findings: P2 checkout/POS expiry may block an otherwise valid same-key replay and cart checkout runs it before validating the key; P2 QueryDr may persist the pre-transaction attempt status on UNRESOLVED after a concurrent IPN changes it. These scenarios were traced statically. Application files were not edited in this review.
- Fresh tests: Maven 22/22 (expiry, staff, payment initiation, reconciliation, QueryDr and Void); Vitest 166/166 (api/session/cart-flow); docker compose config and git diff --check passed. SQL integration logs from implementation reviewed, not rerun. Docker Linux engine pipe remains missing and live Nginx smoke remains pending.
- Next: preserve same-key replay before lazy expiry and use current locked attempt state when completing reconciliation, then cover those races and run the pending proxy smoke.

## Wave 2 prioritization — 2026-12-03

- Decision for the two Wave 1 review findings (REQ-CHECKOUT-002/003 and ADR-0026/0045): include both at the start of Wave 2 instead of creating a standalone repair wave. Same reviewed HEAD b8eed94b7f0c501a9a9520e5b1982a9ef3c4d227. Apply router and Ponytail full; conservative, one agent, quota UNKNOWN. No release certification change.
- Keep checkout/POS replay and stale QueryDr status as two focused changes with one race regression per issue. Review the payment change before release. The live Nginx smoke remains an independent acceptance item. This decision records backlog order, not Wave 2 implementation.

## Wave 2 first repair slice — 2026-12-03

- Approved scope: two findings in the Wave 1 follow-up review. REQ-CHECKOUT-002/003/004 and ADR-0021/0026/0045 apply. Observed dirty HEAD b8eed94b7f0c501a9a9520e5b1982a9ef3c4d227. Router F0B91A40E6F5, Ponytail 4.8.4 46A57E26A263, existing code review and transaction research. Conservative, no workers, quota UNKNOWN. Historical certification remains docs/FINAL_FREEZE.md.
- ADAPT existing TransactionTemplate and persisted command keys. Resolve already-committed checkout/POS replay before lazy expiry, retaining the fenced check before insert. Reuse the IPN Order -> Payment -> Attempt locks for QueryDr and complete from the managed attempt state. Next: implement, add focused race regressions and run isolated acceptance. The remaining Wave 2 backlog has not been selected for implementation in this slice.
- User confirmed this turn covers the two agreed findings only. Checkout and POS now return committed replays before expiry with authorization and request matching. The final write still rechecks under the existing account/shift fence. QueryDr reuses the IPN Order -> Payment -> Attempt locks and records both states from that managed attempt. Updated ADR-0026 and ADR-0045.
- Verified: 151 unit tests passed in backend/target/wave2-first-slice.log. SQL isolation: checkout 38/38 in backend/target/wave2-checkout-rerun.log, POS 17/17 and VNPAY 46/46 in backend/target/wave2-first-slice.log. The first checkout test fixture used an overlong branch code; the checkout rerun used a corrected fixture and also checked that a blank key does not trigger expiry. Added regressions for a replay leaving another hold alone and an unresolved QueryDr response with a concurrent IPN transition. Test databases shoe_wave2_20261203_90d471 and shoe_wave2_checkout_20261203_a46d72. Maven ran the acceptance profile with the local Mockito agent and Windows Integrated Authentication. Both agreed items complete.

## Wave 2, item 13 — Styling and Fit Analysis — 2026-12-03

- Objective: continue Wave 2 with confirmed styling/Fit defects in item #13. REQ-AI-001 and REQ-FIT-001/002 apply. Observed dirty HEAD b8eed94b7f0c501a9a9520e5b1982a9ef3c4d227. Router F0B91A40E6F5, Ponytail 4.8.4 46A57E26A263, reuse-first guidance. Conservative, one agent, quota UNKNOWN. Certified snapshot remains docs/FINAL_FREEZE.md.
- ADAPT JDK URI handling and the existing in-memory ImageIO pattern from StylingImage. Use the existing storefront price, publication, stock and merchandising rules in a bounded SQL projection for suggestions. Sources: https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/net/URI.html and https://docs.oracle.com/en/java/javase/25/docs/api/java.desktop/javax/imageio/stream/MemoryCacheImageInputStream.html.
- ADR-0006/0036 defer shared session and rate enforcement until a multi-instance design is approved. The API contract explicitly caps two in-flight Styling analyses. Both boundaries are retained. Next: inspect mock HTTP URL cases, malformed Fit images, and real SQL candidate query equivalence. Remaining items #14–18 await sequencing preference.
- User chose acceptance item by item, closing #13 before moving on. Implemented /v1 base URL normalization (root, trailing slash, /v1, /v1/), bounded AI suggestions with SQL TOP (12), and in-memory Fit decoding with stable bad-image responses. No other Wave 2 item was implemented in this slice.
- Verified 154/154 Maven unit tests and 16/16 integration tests (13 catalog, 3 Fit endpoints) in SQL Server database shoe_wave2_styling_20261203_c26f16. All 37 migrations applied. Provider URL tests use an HTTP stub on localhost. Candidate test matches the first 12 eligible results from the storefront catalog and excludes the selected product. Fit tests exercised truncated JPEG and PNG. Evidence backend/target/wave2-styling-catalog.log; Maven acceptance with cached Mockito agent and Windows Integrated Authentication. git diff --check passed.
- Next Wave 2 item is #14. Gather query counts and query plans for the reported hotspots; evaluate reporting scope errors separately and preserve the approved consistent reporting isolation and public contract.

## Wave 2, items 14–18 — 2026-12-03

- Scope: user authorized the full Wave 2 follow-up after item 13. Requirements REQ-SEC-002/003, REQ-INV-001/002, REQ-RPT-001, REQ-POS-001/002, REQ-PROMO-001/004/005. Observed dirty HEAD b8eed94b7f0c501a9a9520e5b1982a9ef3c4d227. Router F0B91A40E6F5, Ponytail 4.8.4 full 46A57E26A263, reuse-first and code review. Conservative, one agent, quota UNKNOWN. Certified snapshot remains docs/FINAL_FREEZE.md.
- ADAPT JDBC projections and batching while preserving current permission scopes and response contracts. Transfer, Staff Access, POS, automatic campaign scopes, campaign product references and merchandising sales now use set-based reads. Order list already batches promotion adjustments. Reporting handles empty active scope without a server error and preserves ADR-0025 snapshot isolation. V38 adds five read indexes. Verified migration on SQL Server test data. Production-sized execution plans and write overhead remain unmeasured. SQL Server index design reference: https://learn.microsoft.com/en-us/sql/relational-databases/sql-server-index-design-guide?view=sql-server-ver16.
- Fixed eight operations views. Added mounted tests for POS scan/tender, publication warnings, stale claim responses, slow shipping districts, and explicit voucher copy. New SQL acceptance covers scoped and global staff HTTP endpoints, shipping edit scope, and the exact eight-hour session boundary. Existing VNPAY signed response and multi-SKU transfer/checkout tests were rerun.
- Kept shared storefront styles and translations in the entry, and lazy-load operations APIs, exclusive CSS and translations with those routes. JS+CSS entry 444.20 to 360.28 kB raw and 120.71 to 103.15 kB gzip from Vite. Two new 640x480 WebP thumbnails total 48,988 bytes versus 4,842,055 bytes of original PNGs. Chrome 390px production preview with mocked API verified guest gets no operations chunk, WebP serves and the Vietnamese POS loads both assets and updates its location on register selection. Nginx gzip/cache configured using native directives https://nginx.org/en/docs/http/ngx_http_gzip_module.html and https://nginx.org/en/docs/http/ngx_http_headers_module.html. Compose config validates. Live Nginx test including Wave 1 forwarded headers and 5 MiB multipart remains blocked by absent Docker Linux daemon.
- Removed 335 tracked review snapshots (36,029,860 bytes), eight unused frontend exports, four unused promotion JPA classes and Actuator. Moved five provider fixture classes to test sources. Preserved existing asset originals and historical migrations. Confirm reporting date/pagination contract and the rollout to retire legacy single-item checkout and unfenced legacy inventory adjustment before changing public behavior. ADR-0006/0036 multi-instance session/rate policy and the approved Styling concurrency stay open only if deployment scope changes. Legacy FULFILL_PICKUP remains in historical authority evidence and seeded grants.
- Verification: 154 unit and 135 SQL Server integration tests passed against shoe_wave2_verified_20261203_852a with 38 migrations in backend/target/wave2-verified.log. Frontend 442 tests across 34 files, wave2-vitest.log. Typecheck and production bundle passed in wave2-frontend-build.log. The Maven production package in wave2-package.log excludes the payment fixtures and Actuator. Git diff --check passed. Next exact steps are the pending contract choices and live Nginx smoke when a Docker or Nginx runtime is available.

## Wave 2 independent retest — 2026-12-05

- Requested: rerun Wave 2 with subagents and Ponytail, covering the repaired checkout/POS and VNPAY replay paths plus items 13–18. Current dirty HEAD b8eed94b7f0c501a9a9520e5b1982a9ef3c4d227; certified baseline remains docs/FINAL_FREEZE.md. REQ-CHECKOUT-002/003/004, REQ-SEC-002/003, REQ-INV-001/002, REQ-POS-001/002, REQ-PROMO-004/005, REQ-RPT-001, REQ-AI-001 and REQ-FIT-001/002 apply. Earlier pending contract and rollout decisions are outside this test request.
- Router F0B91A40E6F5, Ponytail 4.8.4 full 46A57E26A263 and code review. Quota UNKNOWN. User explicitly requested multiple subagents. Three bounded read-only reviews are split across SQL/business correctness, Vue workflows, and AI/proxy/package. Main agent is the only ledger writer. Reuse existing Vitest, Vite and Maven acceptance suites against a new local database; reconcile results at test exit. Cost estimates are qualitative and usage telemetry has not been observed.
- Retest evidence: Vitest 442/442 across 34 suites with `npm.cmd test -- --maxWorkers=2 --hookTimeout=30000 --testTimeout=30000` (wave2-retest-vitest-serial-20261205.log). Default parallel first run timed out in router import; both router tests passed on rerun. `npm.cmd run build` passed; packaged JAR excluded Actuator, payment fixtures and removed promotion entities. Frontend subagent fresh targeted Vitest 161/161. Styling/Fit subagent fresh JUnit 10/10.
- Docker Desktop initially timed out starting, but its Linux engine became reachable on an authorized follow-up. `docker compose config --quiet` and real `nginx -t` passed. Isolated Nginx image 1.29-alpine used the checkout config and production dist with a local Node echo upstream. Gzip/immutable cache, SPA fallback, asset 404, forwarded-header normalization, 5 MiB multipart transit and 413 over the request limit passed. Nginx reported X-Forwarded-Port=80 on an ephemeral host port. No app impact observed. Logs wave2-retest-nginx-20261205.log. Containers and dedicated network stopped/removed; images cached locally.
- Findings: campaign usage counts stay stale after a revoke; lazy CSS overrides the small-screen storefront admin grid and POS/report readable-text rules. Chrome 320 px synthetic CSS probe measured 336 px scroll width after loading the lazy CSS, and sale label opacity fell from 1 to 0.84. Current page-size bounds permit 2,500 UUID bind values; JDBC SELECT probe succeeded with 2,000 and rejected 2,500 with SQL Server error 8003. Same driver probe under Asia/Ho_Chi_Minh bound 03:00 UTC as 10:00 via Timestamp compared with correct 03:00 via UTC LocalDateTime. Receipts wave2-retest-css-20261205.log and wave2-retest-jdbc-20261205.log. The JDBC probes establish database/driver behavior and were paired with source review of the affected call paths; they did not invoke the affected HTTP endpoints. Transfer command suites lack the new list-read coverage.
- Final Maven receipt: `mvn -o -B -ntp -Pacceptance -Dit.test=<17 suites> -DargLine=<local Mockito agent> verify`, exit 0 on 2026-12-05 at 12:13 ICT. 154 unit and 189 integration tests passed, zero skipped. Fresh SQL Server database shoe_wave2_retest_20261205_41d2 migrated through V38. Checkout 38, VNPAY 46, POS 17, Fit 3 and storefront catalog 13 included. Full receipt backend/target/wave2-retest-20261205.log. Git working and cached diff whitespace checks passed. Findings remain open for a repair slice. Application source and contracts were not changed during retest.

## Wave 2 retest repairs — 2026-12-05

- User approved the two proposed repair groups: bounded order-history lookups, UTC POS and merchandising query binding, campaign usage refresh after voucher revocation, and responsive/readable operations CSS. REQ-ORD-002, REQ-POS-002, REQ-PROMO-005 and scoped storefront management apply. Dirty HEAD b8eed94b7f0c501a9a9520e5b1982a9ef3c4d227. Certified baseline remains docs/FINAL_FREEZE.md. Router and Ponytail 4.8.4 full, existing regression suites, quota UNKNOWN, one agent. Scope excludes Nginx forwarding, reporting contract and legacy route retirement.
- REUSE 1,000-ID batching used by promotion product references, UTC LocalDateTime JDBC used by reporting, and the existing GET of one promotion campaign. Remove conflicting CSS in the lazy sheet and colocate the mobile grid with its default. Verify a 50×50 real HTTP order history, POS price boundary and merchandising time windows under UTC and Asia/Ho_Chi_Minh, campaign selection during revoke, and built CSS in Chromium.
- First UTC run reached 154/154 unit and 59/60 SQL tests. The new large-page fixture exposed a second failure for nullable historical reservation links, with Map.get(null) throwing after product batching. The list now preserves an absent expiry for those lines. The complete Asia/Ho_Chi_Minh focused run passed 5/5, including the large page over actual HTTP, the scheduled POS price boundary, and three merchandising tests with explicit UTC fixture dates and returned promotion windows. Database shoe_wave2_followup_vn_d1e9, log backend/target/wave2-followup-vn.log.
- Frontend 444/444 across 34 files and `npm.cmd run build` passed. Mounted tests prove status and count refresh with or without changing campaigns mid-command. Chrome on compiled CSS proved the heading fits at 320/768 px with one column, fits at 1024 px with two columns, and all four affected POS/report labels compute opacity 1. Evidence backend/target/wave2-followup-vitest.log, wave2-followup-build.log and wave2-followup-chrome.log.
- Final UTC acceptance passed 154/154 unit and 63/63 SQL integration tests with 38 migrations on shoe_wave2_followup_final_6b12. Checkout 39/39, POS 18/18, merchandising 3/3 and campaign administration 3/3. Maven acceptance used the local Mockito agent, Windows Integrated Authentication and the existing integration test profile. Log backend/target/wave2-followup-final.log. Git working and cached diff whitespace checks passed.

## Wave 2 remaining fixes and independent review — 2026-12-05

- User requested another subagent review and implementation of remaining Wave 2 fixes. Baseline dirty HEAD b8eed94b7f0c501a9a9520e5b1982a9ef3c4d227; certified baseline stays docs/FINAL_FREEZE.md. REQ-ORD-002/REQ-CHECKOUT-002/003, REQ-PROMO-005, REQ-POS-002 and the transfer list from REQ-INV-002 apply. Router and Ponytail 4.8.4 full, one independent read-only reviewer, main writer, quota UNKNOWN. Report range/pagination and legacy endpoint rollout choices were asked in chat. Existing API contracts are published in docs/API/OPERATIONS.md. Postman CLI is signed out with no bound workspace, so organization-wide caller discovery was unavailable.
- The reviewer reran 148/148 focused Vitest tests and found the historical null reservation on the detail route and an overlapping campaign mutation overwriting usage. Fixed both using the existing detail view builder and one busy state across operations. Extended large-page HTTP regression to request detail and the mounted revoke regression to exercise the overlapping publish action. Main frontend tests 444/444 and production build passed.
- Compose now supplies the published frontend port to the Nginx official template renderer. The real Nginx 1.29-alpine container with a mock upstream passed `nginx -t`, gzip/cache/fallback, replacement of forwarded headers, matching port 8088/18088, and multipart transfer at 5 MiB with 413 for requests over 6 MiB. Containers and network were cleaned up. Evidence backend/target/wave2-remaining-nginx.log.
- Added SQL integration coverage for transfer list grouping and two-location scope. POS variant search now finds expired orders for the candidate list in one query while preserving per-order expiration transactions and idempotent replay. Added SQL regression for two distinct holds in the same search. Remaining checkout and payment acceptance in progress.
- Backend before POS expiry batching passed 154 unit and 50 SQL tests on shoe_wave2_remaining_82af, including actual large history detail, transfer list grouping and scope, and campaign administration. Maven/Failsafe exit 0, backend/target/wave2-remaining-sql.log. Final acceptance reruns stock hold batching with POS, checkout, VNPAY, and reporting on a separate database.
- Final batch-health run passed 154 unit and 110 SQL integration tests on shoe_wave2_hold_batch_e816, with checkout 39, reporting 6, VNPAY 46 and POS 19. Maven/Failsafe exit 0 at 13:41 ICT. Evidence backend/target/wave2-hold-batch.log. Git working and cached diff checks passed. Public reporting and legacy routes retain their current contracts pending the two user decisions.

## Wave 2 reporting compatibility and endpoint deprecation — 2026-12-08

- User approved 1A + 2A and emphasized minimum impact. REQ-RPT-001, REQ-CHECKOUT-001/002 and REQ-INV-002 apply. Dirty HEAD b8eed94b7f0c501a9a9520e5b1982a9ef3c4d227, historical certification docs/FINAL_FREEZE.md. Router, Ponytail 4.8.4 full, Postman API engineer/discovery and existing local API contracts verified. Postman CLI is installed but signed out, no external dependency graph available. No workers requested, quota UNKNOWN.
- Keep unpaged response shape, date range, permission checks and transaction isolation. Opt into page/size only on inventory and reconciliation. UI uses 50 and reloads only the selected report on paging. Inventory retains the recent movement evidence cap. SQL pages the balance and reservation lists, and keeps the low-stock count across the filter. Reconciliation uses one ranked SQL result for entries and exception totals, even on a page past the end. SQL Server primary reference: https://learn.microsoft.com/sql/t-sql/queries/select-order-by-clause-transact-sql.
- Mark the old quote/checkout and inventory adjustment endpoints using RFC 9745 Deprecation and successor Link headers. Preserve runtime contracts and leave retirement date for confirmed migration of callers. Documentation docs/API/REPORTING.md and docs/API/OPERATIONS.md. Running SQL and frontend acceptance now.
- Acceptance on 2026-12-08: 154/154 Maven unit tests and 62/62 SQL integration tests (catalog, legacy quote/checkout, managed/legacy adjustments and reporting) on shoe_wave2_compat_20261208_73a1, backend/target/wave2-compat-sql.log. Final single-query reconciliation refinement reran 154 unit and 6/6 reporting SQL integration tests on shoe_wave2_compat_final_a7c9, backend/target/wave2-compat-report-final.log. Vitest 445/445 and production build passed; backend/target/wave2-compat-vitest.log and wave2-compat-build.log. Coverage includes first/subsequent/empty pages, legacy JSON shape, page bounds, a date range over 93 days, full-period totals, successful legacy calls with successor headers, and not reloading other report groups when paging. Follow-up only for future endpoint retirement is verifying callers beyond this repository.

## Wave 2 1A + 2A independent review — 2026-12-08

- User requested a subagent review before starting the next phase. Reviewed the dirty checkout at HEAD b8eed94b7f0c501a9a9520e5b1982a9ef3c4d227, REQ-RPT-001, REQ-CHECKOUT-001/002, REQ-INV-002 and ADR-0025. Certified baseline unchanged. Router, Ponytail 4.8.4 full and code review. User requested multiple subagents, so three read-only slices covered SQL/report contracts, Vue behavior, and legacy deprecation. Quota UNKNOWN, main agent wrote evidence only.
- P2 report UI: a temporarily denied page leaves old financial order references and an enabled action on screen; Chrome production build with mocked HTTP 403 reproduced it (backend/target/wave2-compat-review-scope.log). Preserve the transient-error behavior but clear authorization-denied results and invalidate in-flight reads. P2 discovery: 50 newer settled entries conceal an older payment exception in the dedicated review panel. Chrome with mocked HTTP showed the whole-period count of 1 with an empty panel, then the action on page 2 (backend/target/wave2-compat-review-chrome.log). Provide an independent path to actionable exceptions while preserving totals and contract compatibility.
- P3: successful or unchanged manual reconciliation jumps both reports to page 0. P3: lowStockCount SQL can reflect an insert between the balances read and aggregate under repeatable read; static verification against ADR-0025 and SQL Server isolation semantics. P3 docs: note that unresolved legacy commands retain original route, payload and key while new commands use the successor with required fulfillment/version input. Legacy deprecation headers and routes retained, with no caller migration outside the repo established.
- Reviewer fresh Vitest reporting interaction 5/5. Next phase held for the two P2 follow-ups. No product code was changed during this review.
- Fresh Maven acceptance in shoe_wave2_compat_review_83c2 passed 154 unit and 62 SQL integration tests on 2026-12-08 at 10:24 ICT; 38 migrations applied. Receipt backend/target/wave2-compat-review.log. Working/cached diff whitespace checks passed. Browser findings reproduced separately using the production build and mocked HTTP.

## Wave 2 report review fixes — 2026-12-08

- User approved the five findings from the independent 1A + 2A review. The report UI clears loaded results and fences pending responses on a paging 401/403, fetches an independently paged exception list, and refreshes the current pages after manual reconciliation. The additive reporting filter uses the same authorization, dates, and whole-period exception totals.
- SQL Server reads the balance page and low-stock total from one statement. The API migration guide documents retrying uncertain legacy commands with the same path, payload and key, starting new commands on successors, explicit pickup fulfillment and inventory version fencing.
- Acceptance passed with 154 Maven unit tests, 45 SQL integration tests (39 checkout, 6 reporting), 446 Vitest tests, and a production build. Tests cover a full mixed page hiding an older actionable exception, denied pagination during a pending sibling read, preserving the three current pages, and full totals on empty result pages. Receipts: backend/target/wave2-report-review-fixes.log, wave2-report-review-fixes-frontend.log, and wave2-report-review-fixes-build.log. Source and cached diff whitespace checks passed.

## Wave 2 fix re-review — 2026-12-08

- User asked for independent re-review of the five Wave 2 report and legacy fixes. Scope REQ-RPT-001, REQ-CHECKOUT-001/002 and REQ-INV-002. Observed dirty HEAD b8eed94, historical baseline in docs/FINAL_FREEZE.md. Router, code-review-and-quality and Ponytail 4.8.4 full. Conservative mode with one read-only worker, quota UNKNOWN, no unrelated scope or implementation changes. Check worker findings against a fresh SQL acceptance run and the source.
- Independent reviewer confirmed the four reporting fixes and reran 6/6 Vitest reporting interaction tests (exit 0). Legacy guidance is partial because docs/API/OPERATIONS.md:57 places pickupLocationId on the cart quote request. The quote DTO takes type and destination fields and returns pickupLocations. The selected ID belongs to cart checkout, as verified in the checkout controller and HTTP integration case. Follow-up is a documentation correction.
- Fresh Maven/Failsafe returned exit 0 at 10:54 ICT with 154 unit and 66 SQL tests (13 catalog, 8 inventory, 39 checkout, 6 reporting) on shoe_wave2_fix_recheck_20261208_6e1b. Receipt backend/target/wave2-report-fixes-recheck-sql.log. No application or API documentation edits were made during this review.

## Wave 2 pickup migration guide correction — 2026-12-08

- User approved the remaining documentation fix. REQ-CHECKOUT-001/002, dirty HEAD b8eed94, historical certificate docs/FINAL_FREEZE.md. Router and Ponytail 4.8.4 full, one bounded documentation edit. Updated docs/API/OPERATIONS.md to describe the pickup quote response and the selected ID on cart checkout. Verified against the request DTO, checkout controller and the already-passing HTTP integration test. Runtime source and the prior acceptance baseline were left in place.

## Backend-wide Ponytail review — 2026-12-08

- User requested a backend-wide review with Ponytail. Scope covers the Java backend, SQL migrations, API/application boundaries and regression suites. Working HEAD b8eed94 with existing edits, historical certificate docs/FINAL_FREEZE.md. Primary code-review-and-quality with Ponytail Audit/full 4.8.4 and project router. Conservative local review, quota UNKNOWN, no workers and no product changes. Compare concurrency, payment, authorization and lifecycle paths to the accepted requirements and ADRs. Run the Maven acceptance profile on an isolated SQL Server database and rank concrete findings.
- Source findings: nested REQUIRES_NEW on five fulfillment mutations retains the outer connection; promotion edit can update scopes after concurrent publication; Void conflates local apply errors with unknown provider outcomes; QueryDr can strand a command at QUERYING before evidence persistence; delivery checkout replay depends on live address reference data; shipping transition can report success when its compare-and-set changes zero rows; bounded fulfillment and transfer queues can hide actionable work; saved voucher fields can mix revisions; null request items can become 500 in transfer and merchandising copy. These are code-review findings, not reproduced by the existing suite. Ponytail candidates are shared storefront promotion selection SQL, batching cart expiry with the existing variant-list lookup, and using Slice for order history where only hasNext is consumed.
- Maven acceptance verify finished at 11:26 ICT, exit 0, on isolated SQL Server database shoe_backend_audit_20261208_a184. Fresh schema applied V1–V38, with 154 unit tests and 265 SQL integration tests passing, plus upgrade cases. Receipt backend/target/ponytail-backend-audit-sql.log. Working and cached diff whitespace checks passed. Recommended next slice starts with fulfillment transaction boundaries and promotion revision immutability, with independent regressions for each.

## Backend audit remediation — 2026-12-08

- User requested implementing backend audit findings in priority order with an independent subagent review before handoff. Dirty HEAD b8eed94, historical certificate docs/FINAL_FREEZE.md. Scope REQ-FUL-001/002, REQ-PROMO-002/005, REQ-CHECKOUT-002/004, REQ-PAY-002/004, REQ-INV-002 and shipping/merchandising defects. Router, Ponytail 4.8.4 full, code review and existing API contracts. Conservative mode, quota UNKNOWN, dedicated fulfillment and payment workers and a separate reviewer. Reuse Spring transaction templates outside nested locks, SQL compare-and-set, persisted checkout snapshots and existing provider-evidence architecture.
- First focused run on shoe_audit_fixes_primary_20261208_ab78 passed 155 unit and 72 SQL tests, including a single-available-connection fulfillment regression, publish/edit race, pickup queue and transfer backlog, delivery snapshot replay and voucher terms. Receipt backend/target/ponytail-backend-fixes-primary.log. Final run will cover the additional shipping race, input validation, payment changes and V39 if admitted.
- Continued 2026-12-09. First full verify stopped on SQL Server compiling V39 constraint before the new column was visible. Separated DDL into batches using GO. Fresh rerun on shoe_audit_fixes_20261209_07ba has applied V1–V39. V38-to-V39 legacy attempt assertions are in FlywayV27UpgradeExternalIT.
- Independent reviewer checked P1, payment/delivery retries, the queue cutoffs, voucher/validation and simplifications. Found the existing customer UI could lose the refund operation key while PROCESSING and QueryDr could rotate the key on IN_PROGRESS. Added same-order, same-action recovery in the order view, retaining the exact key across a PROCESSING response. QueryDr retains its key on IN_PROGRESS, fetch transport errors and explicit safe contention, and releases it on final provider-unavailable. Reviewer independently rechecked both corrections. The order-view key is kept for that mounted view. Full runtime verification in progress.
- Final acceptance on 2026-12-09 at 12:39 ICT: Maven acceptance verify exit 0 on shoe_audit_fixes_20261209_07ba with 158 unit and 273 SQL integration tests. Latest Flyway V39 validated on fresh and legacy data. Frontend final run passed 450 Vitest tests and the production build. Receipts backend/target/ponytail-backend-fixes-retest.log, ponytail-backend-fixes-frontend-final.log and ponytail-backend-fixes-build-final.log. Independent subagent recheck found no remaining material issue in reviewed scope. Queue limits remain 100 with active work prioritized. The shop can resume local Void recovery with the current view's original key, while the HTTP contract supports authorized callers that retain their original key.

## Final Ponytail review before frontend — 2026-12-09

- User requested a final Ponytail review of the completed backend remediation and its two retry UI paths before starting the frontend phase. Observed dirty HEAD b8eed94, historical certificate docs/FINAL_FREEZE.md. Router and Ponytail Review/Full 4.8.4. Conservative mode, one explicitly instructed read-only subagent, quota UNKNOWN. No application edits in review. Compare subagent simplification findings and recheck critical financial, promotion, fulfillment and migration regressions.
- Subagent explicitly opened ponytail-review/SKILL.md and ponytail/SKILL.md (Full) and independently found no frontend blocker. Optional cuts: remove fulfillment-ID pass-through, return VoidView directly from read-only history construction, and derive redundant dispatch booleans from request presence. Estimated 6–7 fewer lines. No application edits during review.
- Fresh Maven verify passed at 12:47 ICT on shoe_ponytail_final_review_20261209_1a63 with 158 unit and 63 SQL integration tests across fulfillment, VNPAY, promotion and legacy Void migration (backend/target/ponytail-final-review-sql.log). Four focused Vitest files passed all 166 tests (backend/target/ponytail-final-review-frontend.log). Current work is ready for the separately scoped frontend phase.

## Frontend Ponytail audit — 2026-12-09

- User requested whole-frontend review after backend acceptance. Dirty HEAD b8eed94, historical certificate docs/FINAL_FREEZE.md. Router, Ponytail Audit 4.8.4 and scoped correctness review on checkout, payment, voucher, session, route transitions and operations. No product edits. REQ-CHECKOUT-004, REQ-PAY-001, REQ-PROMO-005 and REQ-UX-001. Conservative local run with quota UNKNOWN.
- Fresh 450 Vitest cases, production build and both diff whitespace checks passed. Temporary mounted probes confirmed a voucher on page two has no path into the Cart picker, and an old payment retry can navigate to VNPAY after the current route attempt changes. Probes assert observed behavior and used mocked API responses, without live provider calls. Removed the temporary source after collection. Logs backend/target/ponytail-frontend-audit-test.log, ponytail-frontend-audit-build.log and ponytail-frontend-audit-probes.log.
- Source-only risk: cross-tab checkout key read/create/write has no shared atomic boundary. Add a two-tab regression before changing the existing key lifecycle. Ponytail optional cuts: 55 verified standalone CSS rule lines plus dead branches of two shared selectors, legacy hero/single-item checkout wrappers used only by tests, and duplicate Cart quote normalization. Next proposed priority is the reproducible payment route fence and voucher claim handoff.

## Frontend audit remediation — 2026-12-09

- User approved the frontend review fixes and requested independent Ponytail verification. Dirty HEAD b8eed94, baseline docs/FINAL_FREEZE.md. Router, Ponytail Full/Review 4.8.4. REQ-CHECKOUT-004, REQ-PAY-001, REQ-PROMO-005 and REQ-UX-001. One read-only worker, conservative quota UNKNOWN. Use the existing voucher ownership endpoint and the existing per-origin Web Locks platform capability. Keep provider and checkout HTTP contracts. Confirm through mounted tests, focused cross-tab simulation and full frontend build.
- Payment retry now follows the route attempt and account session. Voucher links resolve existing claims and preselect eligible vouchers in Cart for explicit application. New checkout validates the persisted cart under the per-account browser lock, including missing cart storage. Recovery retains the exact saved command and key. Removed unused CSS and frontend API wrappers without adding dependencies.
- Final code passed 456 Vitest tests in 34 files and the production build on 2026-12-09. Working and cached diff checks passed on 2026-12-10. Evidence: backend/target/ponytail-frontend-fix-acceptance-test.log and ponytail-frontend-fix-acceptance-build.log. Cross-tab locks and provider responses were simulated. Browsers without Web Locks use the existing persisted command and idempotency path.
- Independent read-only recheck on 2026-12-10 directly applied Ponytail Full and Review 4.8.4. Reviewer verified the missing/invalid-cart guard, the no-POST regression and the original-key replay path. No blockers remained in the reviewed scope. Frontend remediation is ready for handoff.

## Customer behavior retest — 2026-12-10

- User requested another Ponytail pass followed by independent customer-flow testing. REQ-CHECKOUT-004, REQ-PAY-001, REQ-PROMO-005 and REQ-UX-001. Dirty HEAD b8eed94, historical baseline docs/FINAL_FREEZE.md. Router, Ponytail Full/Review 4.8.4 and customer-flow QA. Conservative, quota UNKNOWN, one worker, local test data only. Review checkout persistence, voucher handoff and payment retry, then test via existing tooling. No app edits or release baseline changes.
- Main review found no blocker in the repaired paths. Optional small cut: savedCartDemand can use one sentinel for missing and invalid storage because both callers need the same outcome. Fresh 456/456 Vitest cases across 34 files, production build, and working/staged whitespace checks passed. Logs backend/target/ponytail-frontend-customer-recheck-test.log and ponytail-frontend-customer-recheck-build.log.
- Independent worker applied Ponytail Full 4.8.4 and ran 172/172 focused Vitest cases. It also ran the current production build in Chromium at 390 × 844 with intercepted synthetic APIs. Three cases passed: page-two voucher requires explicit Apply and uses its saved claim; genuine two-tab lock limits the in-flight checkout to one POST and an injected 500 resumes with the identical key/body after reload; a delayed failed payment retry does not leave the newer attempt or send a second POST. Browser and focused test evidence at backend/target/ponytail-customer-agent-browser.log and ponytail-customer-agent-vitest.log. Live backend, actual provider and cross-device execution were outside this run.

## Shopper persona study — 2026-12-10

- User requests multiple independent shopper personas and purchase decisions. Scope REQ-UX-001/003, REQ-CHECKOUT-002 and REQ-PROMO-005. Dirty HEAD b8eed94, historical certificate docs/FINAL_FREEZE.md. Router, customer-flow QA and Ponytail Full 4.8.4 for harness reuse. Three explicitly requested independent shopper slots cover budget, sizing confidence, and urgent pickup. Quota UNKNOWN, one bounded browser pass and independent evidence per worker, root reserves a cross-check. Current built frontend, controlled demo data or browser fixtures, no production app changes, external transactions or real user data.
- All three independent Chromium sessions exited successfully on the current production build. Budget, Vietnamese desktop 1366×900, 6→8/10 and would buy at the synthetic 1.430M VND delivered. Guest delivery area survived login, but two trips from signed-in cart to an offer and back reset delivery to pickup and wiped the area. Voucher eligibility feedback and price math worked. Size confidence, Vietnamese mobile 390×844, 5→7/10 and would buy conditionally after seeing size-exchange terms and the final total. A wide-fit suggestion applied EU41 in the sold-out cream variant without a warning in the visible consultation panel, then changing to black kept EU41 and allowed adding one item. Urgent pickup, Vietnamese mobile 390×844, 6→4/10 and would not pay for a same-day deadline. The quote showed zero fee and a demo address. Hold and readiness were easily confused before payment. The later injected READY_FOR_PICKUP status gave clear instructions. A separate touch hit-test also confirmed overlap of the sticky purchase bar and EU41 at a specific scroll position.
- Evidence is in backend/target/persona-budget-browser.log, persona-fit-mobile.log and persona-urgent-browser.log with adjacent screenshots. Prices, availability, AI output, pickup state and payment boundaries are controlled fixtures. Intent scores are persona judgments, not research with live customers. No application or release certification change.

## External shopper review assessment — 2026-12-10

- User requested assessment of the attached five-persona review. REQ-UX-001/003, REQ-PROMO-005, REQ-CHECKOUT-002, REQ-FIT-001/002 and REQ-FUL-003. Router, code review and active Ponytail Full. Dirty HEAD b8eed94, historical certificate docs/FINAL_FREEZE.md. Conservative, no additional workers requested, no production edits or certification change. Checked code and accepted ADRs, prior real Chromium persona evidence, and ran two targeted local Chromium probes against the current build with synthetic APIs.
- Both targeted probes reproduced: comparison shows the undiscounted price while the catalog shows the active sale, and a guest estimate can show nonzero shipping with an adjacent free-delivery eligibility message. Evidence backend/target/external-review-browser.log, runner external-review-browser.mjs, screenshots external-review-comparison.png and external-review-guest-total.png. Previously reproduced delivery-area loss on offer navigation, mobile size tap obstruction, stock guidance under the fold, and unclear pickup readiness. Verified separate concerns for discount display, registration rate-limit copy and CSS declarations in source. Explicit voucher apply, staged checkout and width sizing constraints are intentional. Forbidden to infer customer conversion, stockroom eligibility or production shipping coverage from the persona report alone. COD, post-fulfillment return/exchange and expanded pickup availability remain scope decisions.

## Shopper review reconciliation — 2026-12-10

- User supplied the other agent's response. Scope REQ-UX-001/003, REQ-CHECKOUT-002, REQ-PROMO-005 and REQ-FIT-002. Dirty HEAD b8eed94, historical certificate docs/FINAL_FREEZE.md. Router and active Ponytail Full; conservative read-only assessment, no additional workers or product edits. Cross-check recent Chromium receipts and accepted requirements without rerunning unchanged cases.
- Both reports agree on four reproducible frontend issues. The cart evidence covers province/district/ward and fulfillment mode, not a receiver street address. The supposed duplicate visible View product text includes a screen-reader-only span and two same-destination links. Demo seeds create one color label per product and AI styling is off by default unless configured. Fixture-based persona intent cannot establish an optimistic or conservative bias or a real conversion score. DEMO-STOCK is a candidate under current code if stock qualifies, and checkoutLocations is also used for delivery origin. Verify the separate operational pickup eligibility before considering any change.

## Independent review of six fixes — 2026-12-10

- User requested review and verification of another agent's six fixes. REQ-UX-001/003, REQ-CHECKOUT-002/004, REQ-PROMO-005 and REQ-FIT-002. Dirty HEAD b8eed94, historical baseline docs/FINAL_FREEZE.md. Router, code review and Ponytail Full. Conservative local checks, no extra worker requested, no application source edits or certification change.
- Fresh Vitest passed 462 tests in 34 files, production build passed and both diff whitespace checks passed. On current production build with intercepted synthetic APIs, two offer hops preserved DELIVERY and all three area codes, but a successful purchase recreated the supposedly cleared signed-in draft. Comparison displayed the sale price and guest estimate displayed the offers-excluded copy. The mobile fit warning settled in view at y=439 on an 844px viewport, and normal size selection worked. At the previously tested lower scroll position, the sticky bar still took the EU 41 hit at y=805 and the touch did not select. Browser receipts backend/target/review-six-budget.log, review-six-compare.log, review-six-fit.log and review-six-urgent-lower.log. A linked voucher outside the first loaded page still uses a generic option label with no amount or minimum.
- Focused Maven PromotionOrderAdjustmentsTest passed with explicit Mockito Java agent, one mocked-JDBC test exercises both single and batch reads for ITEM-only orders. Evidence backend/target/review-six-fixes-maven-agent.log. No fresh SQL Server integration run in this review.

## Round three polish review and Group B planning — 2026-12-10

- User requests independent review of Đợt 1 and a next-step proposal for Đợt 2–5. Dirty HEAD b8eed94, historical certificate docs/FINAL_FREEZE.md. Scope REQ-UX-001/003, REQ-PROMO-005, REQ-FUL-003 and REQ-NOT-001. Project router and code review, conservative local verification, no application edits, automation or scope admission. Proposed Group B grill-me rules need inscription in the project registry and ADR before implementation. Geographic inventory in ADR-0031 targets a legacy GSO-2024 snapshot; 202/2025/QH15 and 19/2025/QĐ-TTg are the source for current 34 provincial units and compatible administrative codes.
- Fresh 470/470 Vitest in 34 files, production build and both diff checks passed. Chromium fixtures confirmed sale-badge contrast 5.35:1, wrapping and fit at 375/390/420px, and primary Track order link on paid pickup. Confirmed mismatch on reopening an already READY_FOR_PICKUP or PICKED_UP order because the new line ignores pickupStatus. Fresh browser runs also reproduced the stored signed-in draft after successful checkout and overlap of the mobile purchase bar over EU41 at y805. Evidence backend/target/dot1-review-test.log, dot1-review-build.log, dot1-badge.log, dot1-paid.log, dot1-budget.log and dot1-mobile.log.
- Proposed sequence: close confirmed UI defects, admit and design REQ-FUL-003 first, then staged return/refund followed by same-price exchange. Reuse financial allocation and exposure rules; current VnPayVoidProvider supports full reversal 02 only and official API specifies partial refund 03, so provider proof and reconciliation are an acceptance dependency. COD and unpaid pickup are separate financial flows; use supported coverage rather than equating geographic data with SLA, and phase in-app after transaction evidence. No actual payment or live backend used in this review.

## Đợt 1 acceptance recheck — 2026-12-10

- User authorizes review only and retains next-scope decision. REQ-UX-001/003, REQ-CHECKOUT-002 and REQ-PROMO-005. Dirty HEAD b8eed94, historical baseline docs/FINAL_FREEZE.md. Router and code review. Rebuild, rerun Vitest and the three browser regressions. No application edits or Group B admission.
- Fresh 470/470 Vitest, 34/34 files, production build and both Git diff whitespace checks passed. Reproduced all three outstanding cases using newly built assets in Chromium with synthetic APIs. EU41 at y=805 remains covered at 390×844, a successful order leaves a signed-in delivery draft in session storage, and both READY_FOR_PICKUP and PICKED_UP still show waiting guidance on payment return. Browser confirmed contrast 5.35:1 and wrapping at 375/390/420px, three separate voucher metadata lines, and a disabled Vietnamese expired-voucher option with the correct text. English still displays raw uppercase EXPIRED. Evidence backend/target/dot1-accept-*.log. Review concluded, awaiting user's direction on further implementation.

## ADR-0048 round 3 independent assessment — 2026-12-10

- User supplied the other agent's review and asked to continue the assessment. REQ-FUL-003, ADR-0034 and LIFECYCLES §9. Dirty HEAD b8eed94, historical certificate docs/FINAL_FREEZE.md. Router and code review, read-only ADR review, no workers or runtime implementation. ADR-0048 is PROPOSED. A direct arithmetic probe of §5.1 with net 1 VND over two units showed separate returns both compute zero when zero-value quantities are absent from the allocation fence. §5.4 also treats every late provider response after reconciliation as a no-op, conflicting with the existing requirement to flag contradictory evidence and block further refunds. Require ADR clarification and acceptance cases before activation or V40. No app, ADR or requirement status edits and no SQL/VNPAY integration run.

## ADR-0048 round 4 remediation — 2026-12-10

- User requests implementation and independent Ponytail review. Scope ambiguity between the two outstanding ADR corrections and all of Đợt 2 was surfaced. Continue the common design work first. REQ-FUL-003, ADR-0034 and LIFECYCLES §9. Dirty HEAD b8eed94, historical certificate docs/FINAL_FREEZE.md. Router, Ponytail Full/Review and code review. Conservative, quota unknown, one explicitly requested independent worker. No scope admission, application code, migration or UI edits in this slice.
- Proposed immutable monetary shares at return inspection. Zero shares count toward assigned quantities, preserve positive-only financial allocations, and never dispatch a zero refund. Retries retain original amounts. The exact-integer probe checked 26,010 amount/quantity compositions and the reviewer reproduced the 1 VND and 100,001 VND examples. Revised the late-evidence contract around identity, payment-scoped fencing, atomic dispatch claims, append-only corrections, report projection and explicit legacy VOID compatibility. Added design acceptance cases. No SQL Server or VNPAY instance tested.
- Independent reviewer used Ponytail Full and Review plus correctness review and confirmed the final revisions closed the blockers it found. Effective refund replay, undispatched or legacy attempt handling, correction reporting and underpayment fencing are covered by design acceptance. ADR stays PROPOSED. No response selecting full Đợt 2 was received during this slice.

## REQ-FUL-003 implementation begins — 2026-12-10

- Active user goal admits the full Đợt 2 Online VNPAY scope. Requirements registry and ADR-0048 now distinguish implementation admission from pending acceptance. Baseline b8eed94 with unrelated changes preserved. Router, reuse-first patterns and the requested Ponytail review. Uses the repository's Actor → Order → Fulfillment locking, JDBC and existing permission checks. Quota unknown, one read-only reviewer for this slice.
- V40 adds return requests, return items and a single idempotency ledger. ReturnRequestService implements A1/B1 plus non-exchange approval/receipt and scoped rejection/cancellation. Reviewer found multi-line B1 admission, mutable action replay and a missing SQL rejected-state timestamp guard; all were fixed and independently re-reviewed. Final targeted `mvn -o -B -Pacceptance -Dtest=ReturnRefundShareTest -Dit.test=VnPayPaymentExternalIT#ownerCanRequestReturnAfterHandoverAndCannotConsumeTheSameUnitTwice verify` with integrated SQL authentication and Mockito agent passed on isolated shoe_return_wave2_20261210_final_94b6: Flyway applied all 40 migrations, 3 unit tests and 1 SQL integration test passed. Log backend/target/return-wave2-intake-final-sql.log. No live provider request.
- Remaining scope stays active: A4 inspection with V41 additive return-movement migration, canonical inventory locking/restock and immutable per-line approved shares; then shared financial operation/attempt/allocation, provider evidence and signed correction reporting; then exchange reservation, issue and expiry; wire and test HTTP and UI only with coherent supporting workflow. Add SQL concurrency, wrong-scope staff, quota release, over-refund and dispatch/evidence tests. Re-review final code with Ponytail and run targeted application/browser verification before marking complete.

## REQ-FUL-003 inspection and shared reversal storage — 2026-12-10

- A4 is implemented in ReturnRequestService and V41. It validates disposition counts, locks affected balances in stable order, restocks only sellable units and records the accepted quantities and immutable money shares atomically. Zero-value closures still count toward the cumulative quantity; inspection neither creates a financial operation nor dispatches a provider request. Existing report labels include the new movement in English and Vietnamese.
- Independent Ponytail review passed A4. Its two evidence gaps are now covered in SQL tests: a split of 1 VND over two returns records the first accepted quantity at 0 VND, and a failed restock rolls back inspection writes and allows a subsequent valid command.
- Fresh local SQL Server database shoe_return_wave2_inspect_20261210_dc07 applied V1–V41. With JVM timezone UTC, Maven acceptance passed 3 unit tests and 4 SQL integration tests including the old discounted/free-item VOID regression. Log backend/target/return-wave2-inspection-clean-sql.log. The reused database run hit a duplicate fake provider transaction ID; the clean run passed. Frontend i18n suite passed 10 tests.
- V42 adds the shared VOID/REFUND storage columns and filtered uniqueness. The existing VOID reads and replay now discriminate operation kind. Independent Ponytail static review passed. Upgraded the populated V41 test DB to V42, passed 3 unit and 3 SQL tests and queried the historical reversal fixture: VOID/02, null claim and null allocation quantities. Log backend/target/return-wave2-reversal-upgrade-sql.log. A separate fresh DB shoe_return_wave2_scope_20261210_c6e4 applied all 42 migrations and passed 3 unit and 2 SQL tests covering both preflight branches with a matching VOID, different-order VOID and same-order REFUND, coexisting kinds on one payment, and the old discounted/free-item VOID behavior. Log backend/target/return-wave2-reversal-scope-sql.log.
- Next: finish refund reservation with immutable allocation tuples and capture limits, VNPAY dispatch and evidence reconciliation, signed reporting corrections, exchange operational flows, HTTP/UI and end-to-end acceptance. The refund path is not exposed. No live provider call occurred.

## REQ-FUL-003 VNPAY adapter and preflight — 2026-12-10

- Current scope implements ADR-0048 §§4.3 and 5.3 with the existing VoidProvider, VnPayCrypto and transaction service. The provider request carries operation kind separately from VNPAY's 02 full / 03 partial type. Refund parsing quarantines malformed, unauthenticated, mismatched and unrecognized responses, and retains only bounded diagnostic fields for invalid evidence. Legacy VOID retains its response mapping. Reserve/retry checks capture evidence and provider configuration before recording financial state.
- Independent Ponytail review identified overbroad definitive failure for unrecognized signed codes. Fixed using the provider's documented refund codes and kept ambiguous/pending responses fenced. Independent follow-up found no remaining adapter/preflight code blocker.
- Final Maven acceptance passed 28 unit tests (25 VnPayVoidProvider, 3 ReturnRefundShare) and 3 SQL Server integration tests. Flyway applied all 42 migrations on isolated shoe_return_wave2_provider_20261210_f5c1. Tests cover unknown and definitive outcomes, retry, discounts, and missing configuration on reserve/retry with unchanged key usability and financial state. Receipt backend/target/return-wave2-provider-final-sql.log; git diff --check passed. No live provider request.
- The next financial slice must load exact approved order-item tuples under return scope and take the Payment lock before checking shared capacity. Preserve VOID regression coverage when adding refund reservation, dispatch claims and evidence application. Complete reconciliation, exchange, HTTP/UI and acceptance before advancing REQ-FUL-003 status.

## REQ-FUL-003 refund reservation and retry — 2026-12-11

- A5/A6 reservation is implemented behind the fulfillment application boundary. The command prechecks actor keys outside the transaction, then validates ORDER_CANCEL and location scope and locks actor, order, fulfillment, return and payment before reserving. Amounts and quantities come from inspected order-line shares. The payment and component capacity sums include active and successful reversals. Retry requires a definitively failed latest attempt and preserves exact persisted tuples. The 02/03 choice and positive allocation quantity are saved with the attempted request.
- Independent Ponytail review found an A5 collision with retry keys in the attempt table. The implementation now checks both tables before and after locks and has a regression for retry-key reuse on another eligible return. Independent follow-up found no remaining blocker.
- Maven compiled final sources and passed all 28 targeted unit tests. SQL Server acceptance could not load the application context: tcp/1433 refused the JDBC connection before any test or migration ran (backend/target/return-wave2-reserve-sql.log). SQL diagnostics confirmed local MSSQL$AN stopped and both localhost and IPv4 unavailable. The permitted start command reached Windows, which refused service-control access. First auto-review attempt had hit its usage limit; a later attempt was allowed to execute and reached the distinct host-side blocker. No live VNPAY request or endpoint exposure.
- Next: wire atomic dispatch claims and exact outcome application with return closure, then reconciliation including conflicts/corrections, exchange inventory, HTTP/UI and final acceptance.

## REQ-FUL-003 dispatch claim and refund outcome — 2026-12-11

- Refund execution now commits a dispatch claim before calling VNPAY, reconstructs the request from the persisted attempt and capture, records evidence durably, and applies it only to the matching return and active approved allocation tuples. A successful outcome closes the return, definitive failure releases capacity, and ambiguous outcomes retain capacity. Legacy VOID dispatch uses the shared claim and checks conflicts without re-dispatching historical attempts on replay.
- V43 persists deduplicated verified contradictions and reused provider reversal references. Under the Payment lock, unresolved cases fence new reservations and dispatches and retain pending evidence. Independent Ponytail review caught the duplicate reference ownership case; follow-up passed the fix. A dedicated local evidence-write retry handles the unique-index race without another provider call.
- Maven acceptance passed 30 unit tests and 4 SQL Server integration tests on isolated database shoe_return_claim_20261211_f01. Flyway applied V1–V43. SQL evidence covers inspected 1 VND/type 02, partial/type 03, two threads dispatching the same attempt once, definitive failure and retry with the original approved tuples, successful return closure, a deduped duplicate reference fencing another refund, and legacy VOID regression. Cross-payment contention on the provider reference index is not forced by this test. Git diff --check passed. Local Docker container shoe-wave2-sql-20261211-f01 on 127.0.0.1:14333 bypasses the unavailable Windows service through a separate SQL instance. Receipt backend/target/return-wave2-claim-docker-sql.log.
- REQ-FUL-003 still requires authorized reconciliation, signed corrections and reporting, exchange operations, API and UI, and final system acceptance. No live provider call and no browser or endpoint exposure for refund.

## REQ-FUL-003 ordinary manual refund reconciliation — 2026-12-11

- V44 and RefundReconciliationService record immutable actor/key decisions with provider merchant, original capture reference, outbound request identity, type, amount, settlement reference and evidence hash. The command requires PAYMENT_RECONCILE with live location authorization, applies stored provider evidence first, waits two minutes for a claimed attempt without evidence, and never redispatches. Exact replay returns its original decision. Late evidence that disagrees with the recorded outcome or success settlement reference creates a payment conflict.
- Independent Ponytail review found insufficient evidence correlation and the risk of comparing with current merchant configuration. Improved exact evidence matching and added V45 to store merchant on first refund dispatch. Scoped order/operation/attempt lock predicates prevent touching an unrelated reversal. The internal command accepts operator-attested evidence data; authenticated or otherwise approved retrievable evidence provenance remains a prerequisite to exposing the command through HTTP.
- The initial V44 Docker acceptance passed 30 unit tests and four SQL tests. One additional SQL test stopped in its fixture because the generated branch code exceeded the existing length limit. Shortened the fixture suffix. Final acceptance on isolated shoe_return_reconcile_20261211_e45 passed 30 unit tests and five SQL tests; Flyway applied V1–V45. Tests cover merchant/capture amount binding, grace window, exact replay, definitive release, late identity dedupe/conflict, and the committed provider outcome before a rejected override. Receipt backend/target/return-wave2-manual-reconcile-final-sql.log. Independent recheck passed the internal claimed-attempt slice. No live VNPAY call.
- Next: build multi-attempt reconciliation with signed append-only corrections and reporting, backed by correlated provider evidence. Add safe recovery for reservations that were proven never dispatched under the Payment lock. A null merchant on a historical claimed attempt remains fenced pending provenance. Then finish the approved exchange reservation, inspection, issue and expiry flows, HTTP/UI, and final acceptance.

## REQ-FUL-003 undispatched refund recovery — 2026-12-11

- V46 marks new refund attempts as governed by the dispatch-claim protocol and preserves existing rows as unproven. An authorized PAYMENT_RECONCILE command after the grace window resolves only the latest inspected refund with no timestamp, merchant or provider outcome under the same Order/Payment/Attempt locks as dispatch. It releases the attempt's allocations, records NOT_DISPATCHED with no provider evidence, leaves the inspected return eligible for a new retry generation, and replays the immutable decision.
- Independent Ponytail review found and then confirmed the fix for a merchant present without a claim timestamp. SQL regressions cover that inconsistent row, the legacy flag, the claimed retry, and a concurrent recovery/dispatch race. Fresh isolated shoe_return_recover_20261211_f46 applied V1–V46 and passed 30 unit tests and five SQL integration tests including VOID and reconciliation regressions. Final hardened source passed 30 unit tests and two focused SQL integration tests on populated shoe_return_reconcile_20261211_e45 upgraded from V45 to V46. A direct SQL assertion confirmed both historical provider decisions retained their original source and evidence hashes. Logs backend/target/return-wave2-undispatched-sql.log and backend/target/return-wave2-undispatched-upgrade-sql.log. Git diff --check passed.
- Next: correlated verified provider evidence and multi-attempt conflict resolution with signed append-only corrections, capacity and reports. Continue exchange inventory workflows, HTTP/UI and final acceptance. No live VNPAY request or public recovery endpoint.

## REQ-FUL-003 reversal exception reporting — 2026-12-11

- V47 assigns stable public references to evidence conflicts and projects them in report_reversal_exception, alongside existing unknown/released reversals and refund attempts still processing at the two-minute boundary. Net sales and reconciliation use one date/branch/location/grace filter. Open evidence is reported on its observation date at zero net effect even when all attempts are terminal. Identified conflicts show the attempt amount, while payment-level conflicts show captured exposure. These amounts are per exception, not posted settlements.
- Reconciliation distinguishes REFUND from VOID. ReportsView labels the shared totals as reversals in both locales, explains open evidence, and keeps capture-only QueryDr off refund exceptions. Independent Ponytail review flagged and rechecked the combined labels. Three final frontend suites passed 160 tests and Vue typecheck passed.
- Fresh isolated shoe_return_report_20261211_a47 applied V1–V47 and passed 30 unit tests and four SQL integration tests. Coverage includes boundary timestamps, payment- and attempt-level conflicts, pagination, excluded net effect, terminal scopes, different locations, legacy VOID and shipping/discount regressions. Receipt backend/target/return-wave2-reporting-sql.log. Populated V46 upgrade passed with receipt backend/target/return-wave2-reporting-upgrade-sql.log. Direct follow-up SQL verified two distinct references for both historical open conflicts.
- Next: resolve verified conflicts across all affected attempts under one payment fence and project signed correction rows by original component and committed date. Keep open evidence separate from financial effects. Complete exchange flows, HTTP/UI, and end-to-end acceptance.

## REQ-FUL-003 settlement correction projection — 2026-12-11

- V48 adds conflict-resolution and per-attempt signed correction storage. Shared payment_reversal_component_effect projects active reservations and settled original/corrected amounts by original line or shipping key. Capacity readers and net/product sales consume the same amounts; settlement corrections appear by commit date and aggregate to one reconciliation entry per correction reference. Existing allocation rows stay unchanged and open evidence still contributes zero net effect.
- Independent Ponytail review found no blocker in the projection. The eventual writer must scope its insert to the locked payment and assert one result before clearing a fence. Added a multi-component, same-time pagination regression after review. Final isolated shoe_return_corrections_20261211_b48 applied V1–V48 and passed 30 unit tests plus four SQL integration tests covering both signs, dates, payment and line capacity, multi-component reconciliation pagination, and existing exception and VOID reports. Receipt backend/target/return-wave2-correction-projection-sql.log. Two frontend suites passed 16 tests and git diff --check passed.
- Next: authenticate and correlate detached evidence, implement the complete affected-attempt resolution command with capacity/entitlement checks and append-only persistence, then finish exchange flows, API/UI and outcome acceptance. Reports currently read correction fixtures; the production writer is pending.

## REQ-FUL-003 exchange hold, cancellation and receive — 2026-12-11

- V49 adds dedicated EXCHANGE_HOLD reservations. Approval checks current publication and price under the replacement variant lock, then reserves at the fulfillment location. Staff cancellation releases only the held replacement; customer cancellation remains limited to REQUESTED. Checkout own read/release excludes exchange holds, and inventory reports include them.
- Approval and receive invoke expiry before the write transaction. Receive holds the reservation while checking its deadline. Expired stock release and scoped system audit commit before RETURN_EXPIRED; successful receive replay remains stable beyond TTL, and RECEIVED remains held for later inspection/issue.
- First V49 SQL run exposed a legacy checkout constraint mismatch on handover. Fixed the CHECKOUT predicate and mechanically verified its normalized lifecycle text matches V14. Subagent Ponytail reviewed the stock locks and receipt flow, and the expiry audit now stores branch/location. The i18n suite passed 10 tests. Fresh isolated shoe_exchange_20261211_b49 applied V1–V49 and passed 30 unit plus 3 SQL tests, including refund and checkout VOID regressions (backend/target/return-wave2-exchange-holds-final-sql.log). The final source upgraded the populated V48 correction fixture to V49 and passed 30 unit tests and the forced deadline crossing integration test (backend/target/return-wave2-exchange-deadline-upgrade-sql.log). That test advances time after the lazy scan, before receipt's first time sample; code review additionally checked sampling after the reservation lock. Git diff --check passed.
- Remaining exchange scope: all-or-nothing inspection, issuing the replacement, expiry triggers on the other approved stock entry points, HTTP/UI and final acceptance. Detached VNPAY evidence and the conflict correction writer remain pending independently.

## REQ-FUL-003 exchange inspection and issue — 2026-12-11

- V50 extends the existing movement invariant with EXCHANGE_ISSUE. Exchange inspection is all-or-nothing for customer damage, with optional restock for accepted items and zero refund shares. Issuing consumes the replacement reservation and both stock quantities, writes a unique negative inventory movement, and closes the request atomically. Inspection/issue replays return their original outcome.
- Independent Ponytail review identified checkout acceptance of a consumed exchange hold. Shared checkout locking, adoption and expiry reads now require CHECKOUT purpose, and the new regression verifies rejection of the consumed replacement ID. Follow-up passed.
- Fresh isolated shoe_exchange_issue_20261211_a50 applied V1–V50 and passed 30 unit plus 3 SQL integration tests for accepted/issued exchange, mixed and full customer damage and the refund regression. The deadline fixture now advances time after the reservation lock. SQL log backend/target/return-wave2-exchange-issue-sql.log; frontend i18n 10/10. Final source upgraded populated shoe_return_corrections_20261211_b48 from V49 to V50 and passed 30 unit and 2 focused SQL integration tests, including actual replacement stock deltas and rejection of a consumed exchange hold at checkout (backend/target/return-wave2-exchange-issue-upgrade-sql.log). Git diff --check passed.
- Remaining scope: lazy expiry on all approved stock entry points, customer and operations HTTP/UI and final acceptance, plus authenticated detached VNPAY evidence and the conflict-resolution writer.

## REQ-FUL-003 lazy exchange expiry — 2026-12-12

- ExchangeHoldExpiryService finds due approved holds and releases each in a short transaction ordered by Order, Fulfillment, Return, Reservation and Balance locks. Approval and receipt sweep outside the write transaction. Receipt rechecks its own deadline under the reservation lock and commits expiry before returning RETURN_EXPIRED. Quote, checkout, POS, catalog availability, stock adjustment, receipt and transfer dispatch now invoke the sweep through their existing runtime paths.
- Independent Ponytail review found transfer dispatch would also expire unrelated SKUs at the source. The follow-up passed after scoping by source location and draft SKU and adding the same-location regression. The first SQL run successfully migrated the isolated database through V50 but flagged a stale test principal after a scope assignment. Refreshing the fixture's login fixed that test setup error. Final Maven acceptance on isolated shoe_exchange_expiry_20261211_g50 passed 36 unit and 12 SQL tests (nine transfer regressions and three exchange scenarios). Receipts: backend/target/return-wave2-exchange-expiry-entry-sql.log and backend/target/return-wave2-exchange-expiry-final-sql.log. No migration or live VNPAY call in this slice.
- Next: authenticate detached reversal evidence and correlate via verified outbound or known reversal identity, then apply the conflict-resolution writer. VNPAY's public refund format documents vnp_ResponseId as provider-generated and vnp_TransactionNo as the reversal identifier, with no merchant request ID in the signed refund response. Keep payment-only evidence fenced unless a known reversal identity or independently verified outbound binding is available. Customer/staff HTTP/UI and acceptance remain pending.

## REQ-FUL-003 signed detached reversal evidence — 2026-12-12

- V51 stores server-verified definitive VNPAY refund evidence with the signed capture and reversal identities, merchant, type and amount. Input is strictly parsed and authenticated using the existing VNPAY checksum. Unsigned merchant request IDs do not affect identity or deduplication. The service verifies reconciliation permission and location scope, rechecks the captured payment under the existing Payment lock, and persists evidence plus any conflict atomically. A matching known transaction records evidence without a conflict. Contradictory or unmatched evidence for a known capture fences the payment, and unknown captures return UNCORRELATED. Evidence intake leaves attempts and allocations unchanged.
- Independent Ponytail review found that a known type-02 pre-handover VOID was incorrectly fenced, since VOID and REFUND share the VNPAY command. The follow-up passed after matching known VOID identity against the same signed payment/type/amount. SQL covers that legacy case, repeated evidence, an uncorrelated capture, and equal-value generations where only the known provider reversal identifies the original attempt.
- Populated isolated shoe_exchange_expiry_20261211_g50 upgraded from V50 to V51 and passed 37 unit and 3 SQL tests (backend/target/return-wave2-detached-evidence-sql.log). The final source applied V1–V51 and passed 37 unit and 4 integration tests on isolated shoe_return_detached_20261212_f51 (backend/target/return-wave2-detached-evidence-final-sql.log). No live VNPAY call or HTTP endpoint in this slice.
- Next: use stored definitive evidence with unique attempt identity and trusted outbound outcomes to resolve all affected attempts under the same payment fence. Record outcome decisions, signed deltas, entitlement/capacity and terminal closure/release as one transaction. Ingestion time alone cannot resolve contradictory evidence. Keep uncorrelated payments fenced until additional verified identity exists. Customer/staff HTTP/UI and full acceptance remain pending.

## REQ-FUL-003 multi-attempt reconciliation writer — 2026-12-12

- V52 records each resolution's verified per-attempt outcome or explicit NOT_DISPATCHED proof. The writer locks actor, order, fulfillment/returns, payment, operations, attempts and allocations. It validates complete evidence, payment and component caps, and return entitlement before clearing open conflicts. It closes resolved returns, releases only verified failed or provably undispatched capacity, and appends signed corrections for changes to historical settlement without rewriting terminal attempts. Same-key replay returns the committed command ID. An underpaid settled return, unresolved evidence or inconsistent settlement remains fenced.
- V53 preserves trusted synchronous outbound attribution separately from payment-level evidence, including the original UNKNOWN case and identical evidence hashes. A late attributed response may establish the unique reversal identity needed to adjudicate existing detached evidence. The latest V52 decision governs late evidence even when no signed correction was needed. Known settlement ownership takes precedence over duplicate observations on other payments.
- Independent Ponytail review identified and rechecked the late-evidence replay, attribution, legacy and duplicate-identity fixes. An initial populated SQL run hit a fixed test settlement reference from a prior run. After switching the fixture to per-run references, the upgraded database passed 37 unit and 6 SQL tests. Final fresh isolated shoe_return_conflicts_20261212_h53 applied V1–V53 and passed 37 unit and 8 SQL integration tests, including both sides of replacement dispatch claim, payment-only attribution from UNKNOWN, blocking underpayment and double settlement, balanced signed corrections, cross-payment duplicate replay and VOID. Logs backend/target/return-wave2-conflict-resolution-final-sql.log and backend/target/return-wave2-conflict-resolution-fresh-sql.log. No live provider call.
- Next: expose approved customer and scoped staff return/exchange reads and commands, use authenticated evidence in the reconciliation flow, and finish the customer/staff UI and end-to-end acceptance. Payment-level evidence that still lacks unique attribution remains explicitly fenced.

## REQ-FUL-003 HTTP and UI local acceptance — 2026-12-12

- Customer order detail now shows the confirmed deadline, eligible quantities and published same-price exchange options, plus request history and cancellation while REQUESTED. Operations has an independent paged return queue, exact-request navigation and a focused destination, inspection and issue controls, and a finance workspace independently guarded by ORDER_CANCEL or PAYMENT_RECONCILE. Orders with post-fulfillment refunds no longer leak those refund operations into the pre-handover VOID column of the fulfillment projection.
- The reconciliation dialog displays original and effective reversal outcomes separately. Return command keys survive reauthentication in the same tab; storage is account-scoped and contains digests and opaque command references, with no form payload. Confirmation and immutable payload snapshots protect financial and inspection commands. Independent Ponytail review found and rechecked the key lifetime, mutable inspection payload, queue focus, finance-permission entry points and case-insensitive order ID fixes.
- Local final evidence: 480 frontend tests across 35 files and production build passed. Chromium fixture smoke passed at 390×844 in Vietnamese with keyboard submission and no horizontal return-panel overflow, and 1440×900 in English with queue focus, approve and reconciliation confirmation, and finance-only navigation. 37 targeted backend unit and 12 SQL/HTTP tests passed on isolated shoe_return_partial_20261212_o53 after all V1–V53 migrations. SQL coverage includes exact 0/1 VND split, mixed zero/positive shares, 100,001 VND with out-of-order execution and retry, separate 03 partial reversal identities, scoped role denials, pagination, replay and inventory regressions. Receipts backend/target/return-wave2-handoff-{vitest,build,browser,sql}.log.
- Broader local verification passed 91 integration tests on fresh shoe_return_regression_20261212_p53 (76 payment, 9 inventory transfer, 6 reporting), with 192 backend unit tests in that run. The final backend unit count is 193 after the loopback VNPAY adapter test, which exercises the actual HTTP transport using two type-03 requests on one capture plus type-02 definitive failure and a new request. Receipts backend/target/return-wave2-broad-regression-sql.log and backend/target/return-wave2-adapter-final.log. The final production build, Chromium fixture smoke and 480 frontend tests also passed after the localized notice refinement.
- Sandbox certification remains pending. VNPAY merchant runtime variables were absent from this process environment. No external provider call or public callback was attempted. The separate merchant/callback prerequisites are tracked in docs/REQ-PAY-003-VNPAY-SANDBOX-CERTIFICATION-PLAN.md and ADR-0048 §9.1.

## REQ-FUL-003 real browser/API/SQL acceptance — 2026-12-12

- The production frontend bundle ran in Chromium against actual Spring Boot HTTP endpoints and isolated SQL Server shoe_return_browser_20261212_q53 with all V1–V53 migrations. Runtime used the test provider. Customer at 390×844 submitted an exchange via keyboard, and scoped staff at 1440×900 opened the exact queue entry, approved, received, inspected and issued. The same browser then completed an inspected refund from the scoped finance workspace. SQL confirmed EXCHANGE_ISSUED, one EXCHANGE_ISSUE stock movement and one REFUND_COMPLETED. The temporary browser fixture trigger was removed from test source after execution.
- Maven passed 33 adapter tests and one browser-backed integration test. The native child stdout traveled to the Failsafe dumpstream; combined receipts are backend/target/return-wave2-browser-real-sql.log and backend/target/failsafe-reports/2026-12-12T12-16-32_634-jvmRun1.dumpstream. Screenshot backend/target/return-wave2-real-sql-browser.png.
- This expands the existing local mocked-browser and HTTP coverage through the complete browser-to-database path. No product source or migrations changed in this pass. External sandbox/callback prerequisites remain unchanged.

## REQ-PAY-003 sandbox handoff audit — 2026-12-12

- Updated docs/REQ-PAY-003-VNPAY-SANDBOX-CERTIFICATION-PLAN.md from the V36 baseline to the V53 candidate. The campaign now includes ADR-0048 sequential type-03 partial refunds against one capture and the type-02 retry after a signed definitive failure on a separate order. It identifies the real profile selection, narrow IPN/browser-return ingress, redacted evidence and merchant configuration prerequisites. Independent Ponytail reviewed the handoff against runtime configuration and ADR-0048.
- Executed the documented local presence check. It emitted names and booleans only, made no network requests and reported all seven campaign variables absent in this process. V53 local implementation and receipts remain verified. External sandbox execution still requires merchant-issued configuration and the separately approved HTTPS callback deployment.

## Wave 3 online COD and pay at pickup — 2026-12-12
- Router F0B91A40, Ponytail 46A57E26, conservative single worker, quota unknown. Baseline V53 local only. ADR-0049 proposed after reviewing cart checkout, reservation lifecycle and ADR-0048. No sandbox or POS changes.
- Offline JDK 25 Maven -Dtest=OnlinePaymentMethodTest test passed 3/3 (backend/target/wave3-policy.log). Policy isolated, no runtime exposure. Next confirm settlement ownership, cap population and returns scope, then connect locked checkout and expiry with SQL concurrency coverage. No Wave 3 acceptance yet.
- Inventory now exposes scoped 24h pickup reservation creation using the same checkout stock path. Offline JDK25 Maven suite PayAtPickupReservationTest,InventoryBalanceTest,OnlinePaymentMethodTest passed 6/6 in backend/target/wave3-hold-final.log after removing Mockito startup dependency. ADR-0005 requires active shift for cash. No checkout exposure or SQL expiry acceptance yet.
- V54 online_cash_method nullable for legacy orders. Cart factory records the method, existing service passes VNPAY until decisions are confirmed. PaymentAttemptService rejects cash before replay after ownership check. Maven JDK25 with local Mockito javaagent 9/9 backend/target/wave3-order.log. SQLCMD -I tempdb rollback tested exact V54 against minimal table, preserving legacy rows, accepting both valid pairs and rejecting COD without shipping. Full Flyway and real checkout acceptance outstanding.
- 2026-12-12 V54 verified on isolated local SQL Server shoe_wave3_guard_20261212_f54. Maven acceptance applied V1–54, pickupHandoverIsIdempotentAndLocationScoped passed (backend/target/wave3-flyway.log). persistedPickupCashMethodRejectsVnPayAndDeliveryOnlyCod passed (backend/target/wave3-persistence.log), using JDBC to set cash method on a checkout fixture. No cash checkout or settlement acceptance implied.
- Wave 3 order read model now projects paymentMethod. V54 readOwn SQL check passed (wave3-read.log). Frontend commerce-render/cart-flow/i18n 188/188 and production build passed. Chromium fixture wave3-browser.mjs verified order details 390 COD, 1280 PAY_AT_PICKUP and 390 VNPAY, cancellation retained and no horizontal overflow after explicit EN selection. Payment method selection and settlement remain pending.
- Wave 3: checkout method replay checked on both paths, browser restores method with key. Fresh non-VNPAY placement explicitly unavailable pending ADR-0049 decisions. Independent Ponytail reviewer wave3_guard_review flagged case-insensitive ENUM check. Fixed in V55 with BIN2 and byte lengths, left applied V54 index intact. Maven SQL Server upgrade and replay guard passed (wave3-canonical.log); Vitest recovery/API/cart-flow 201/201 and build passed (wave3-recovery.log, wave3-build2.log). Await cash custody, limit population, returns scope.

## Wave 3 online cash acceptance — 2026-12-13
- Owner confirmed ADR-0049: actual collection by cashier on open matching shift, internal COD only, two pending cash orders combined excluding VNPAY, post-sale cash returns deferred. This supersedes the temporary cash admission block. Router + Ponytail, checkout, fulfillment and UI workstreams, independent review and follow-up.
- Implemented cart choice/recovery, queue, checkout limits, holds, expiry, cancellation, dispatch, refusal and collection, shift and reporting attribution. V54–57. Scoped reads expire overdue pickup holds. Cash tender and final issue share the transaction. On lost response cashier can replay without taking payment twice.
- Independent Ponytail found stale expiry, ambiguous receipt retry and dispatch copy issues. All three addressed and statically rechecked by wave3_final_verify. Frontend build passed, 35 files/491 Vitest passed on constrained-worker rerun following one router timeout. Chromium fixture w3-ui-browser.mjs passed five customer/staff cases at 390/1280. Browser uses mock API. Backend HTTP tests use real Spring and isolated SQL Server.
- wave3-fresh.log: Flyway V1–57, 8 focused unit + 14 integration tests passed. Prior repeated reporting fixtures collided on stub transaction IDs across JVM restarts. TestVoidProvider now generates independent transaction numbers. wave3-repeat.log: all 8 + 14 passed against previously used database. No external payment requests or deployment.
- Final wave3-voucher.log: same suite passed with COD voucher held beyond 24 hours, redeemed on settlement or released on refusal. HTTP checkout and cash collection/refusal, unauthorized collection rejection, concurrent admission/expiry/refusal and reporting verified.

## Wave 4 — 2026-12-13
- Project router and Ponytail. Owner approved 34 province two-level addresses preserving legacy evidence, 09:00–21:00 configurable daily demo hours and 30–60 minute estimates, demo Hanoi 30k and other provinces 45k. ADR-0050. Baseline V57 → V60. No production rate publication or deployment.
- V58 uses attributed CC BY 4.0 source, 34 provinces and 3,321 wards with validated per-province counts and distinct codes. V59–60 hours and explicit sales floor exposure. Review fixed same-province legacy transition and restricted automatic stock opt-in to demo IDs. Independent wave4_review rechecked with no remaining blockers in scope.
- Maven acceptance wave4-v60.log, clean SQL Server V1–60. Guest and signed-in ranges, two-level and old snapshots, demo restart/rates, branch privacy and hours. Production build and Vitest 494/494 in w4-final-build.log and w4-final-test.log. Chromium fixture verified guest and legacy conversion at 390 and 1280, PDP at 360 and 1280. No combined live browser/SQL claim. Production requires explicit rate and branch visibility configuration.
