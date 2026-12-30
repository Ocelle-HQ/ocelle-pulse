# Evidence: promotion gates and zero new Sonar issues (#16)

**Mission**: promotion-gates-01MAYK8Z | **Branch**: pulse/promotion-gates | **Date**: 2026-12-30
**Mission PR**: #77 (ready) | **Final implementation SHA (T024 clean control)**:
`df6ce568279bf20e134a97bb2d1c16a0954b4ed5` (tree identical to `e01eede` — all disposable control
surfaces reverted before the final revision, N-4/M-05)
**Interpretation (recorded)**: the clean trusted control binds to the final *implementation*
revision; the evidence.md commit itself is docs-only (kitty-specs paths) and cannot affect gate
semantics — its triggered run is the SC-002 "then regression run" leg.

## Commands (bound to the tested commit)

- Offline suite: `python3 -B -m unittest discover -s ci` → 40 tests, OK (WP02 hardening + rounds
  2–3; also run on the hosted control runner — run 52655221790's own log prints "Ran 40 tests").
- Repo gates: `python3 ci/validate.py` → exit 0; `bash ci/check-tools.sh` → exit 0 (actionlint +
  oasdiff); `./gradlew assure` per the documented JDK setup (runs inside the `verify` job of every
  captured PR run).
- CI timing: `python3 tools/ci_minutes/report.py ready 52655369454 52655369437`. The draft-era
  Security run 52400172392 was SKIPPED (draft-gated), so `report.py draft` has no second run to
  pair — it answers "security run unavailable" / comparison "incomplete"; the recorded 82 s /
  1.37 runner-min figures reproduce from the Pulse run 52400172389 alone and are within target.
- Promotion check under test: shipped hardened `ci/sonar.py`; induced-evidence refusals via the
  disposable control workflow `.github/workflows/pg-control.yml` (commits `63d08c0` + trigger
  `b143c4e` + harness fix `040c907`; removed by revert `df6ce56` — N-4).

## Fixture versions

- Offline refusal fixtures: `ci/fixtures/*.payload` (18 files) and suite `ci/test_sonar.py`
  (40 tests) at `df6ce56`. Inventory: missing/stale/mismatched report-task + ce/task payloads, gate
  payloads (ok / always-missing / omitted-fudged / rating-regression / violations-nonzero), issue
  totals (open/accepted × zero/present), push + PR events.
- Control-workflow induced inputs: the shipped fixtures plus live read-only `ce/component` task ids
  (per-case mechanism recorded in the run log; never `project_analyses` keys — research.md P6).
- WP02 round-3 fudge-counter change (DM-6): `125095d` merged via `e976413`; spec erratum `793aae9`.
- WP02 round-2 binding fix (merge-ref ancestry): `aa4ae8f` merged via `965437a`.

## Sanitized run links (Pulse CI unless noted; public repo URLs are safe identifiers)

| Round | Run | Stage | Outcome |
|---|---|---|---|
| T019 draft | [52400172389](https://github.com/Ocelle-HQ/ocelle-pulse/actions/runs/52400172389) | draft | success — 82 s / 1.37 runner-min |
| T020 r1 (S1135 TODO `eb2ebca`) | [52400562506](https://github.com/Ocelle-HQ/ocelle-pulse/actions/runs/52400562506) | ready | FAIL — WRONG REASON: `binding: checkout identity does not match the PR head SHA` (round-1 defect; fixed by WP02 r2 `aa4ae8f`/`965437a`) |
| T020 r1 re-prove | [52404377039](https://github.com/Ocelle-HQ/ocelle-pulse/actions/runs/52404377039) | ready | binding PASSED post-fix; refusal `condition: new_coverage omitted at 3972 new lines` → DM-6 finding |
| (build failure) | [52412682306](https://github.com/Ocelle-HQ/ocelle-pulse/actions/runs/52412682306) | ready | build failure — status.json merge-marker contamination; fixed by `7900e07` |
| T020 r3 (S1135 TODO) | [52412900827](https://github.com/Ocelle-HQ/ocelle-pulse/actions/runs/52412900827) | ready | PASS — binding BOUND; `note: new_coverage omitted below the 20-new-line fudge boundary (2 new lines)`; new_violations=0 → **S1135 INACTIVE (C-008 fired)** |
| T020 S1128 attempt 1 (`a906f7d`) | [52413565972](https://github.com/Ocelle-HQ/ocelle-pulse/actions/runs/52413565972) | ready | PASS — new_violations=0 → S1128 inactive |
| T020 S1128 attempt 2 (re-trigger `bc4c448`, post DM-8 activation) | [52632864932](https://github.com/Ocelle-HQ/ocelle-pulse/actions/runs/52632864932) | ready | PASS — new_violations=0 → activation attempt ineffective (DM-9) |
| Green regression leg (revert `e01eede`) | [52647195591](https://github.com/Ocelle-HQ/ocelle-pulse/actions/runs/52647195591) | ready | success — notes for BOTH omissions at 0 new Java lines (DM-6 path proven hosted) |
| T022 control workflow run 1 (`b143c4e` push) | [52647808679](https://github.com/Ocelle-HQ/ocelle-pulse/actions/runs/52647808679) | pg-control | 6/7 match — stale-evidence `match=False` (expectation predates round-2 workspace check); STOP captured → DM-11 |
| T022 control workflow run 2 (harness fix `040c907`) | [52655221790](https://github.com/Ocelle-HQ/ocelle-pulse/actions/runs/52655221790) | pg-control | SUCCESS — 7/7 `match=True` + `CONTROL VERDICT: every induced input refused for the recorded reason; offline suite green` |
| (superseded Pulse CI, fix push) | [52655228947](https://github.com/Ocelle-HQ/ocelle-pulse/actions/runs/52655228947) | ready | cancelled by concurrency (record) |
| T023 fork draft | [52655567573](https://github.com/Ocelle-HQ/ocelle-pulse/actions/runs/52655567573) | draft (fork PR #78) | success — ALL Sonar steps (export/scan/check/guard) skipped, draft-gated; no scan, no secrets |
| T023 fork ready | [52655831174](https://github.com/Ocelle-HQ/ocelle-pulse/actions/runs/52655831174) | ready (fork PR #78) | FAILURE — guard exits 1 before any scan (below) |
| T024 clean control (revert push `df6ce56`) | [52655369454](https://github.com/Ocelle-HQ/ocelle-pulse/actions/runs/52655369454) + Security [52655369437](https://github.com/Ocelle-HQ/ocelle-pulse/actions/runs/52655369437) | ready | SUCCESS — pass log with safe identifiers |

## Control outcomes (fail-first → pass → regression, SC-002)

| Control | Tested commit (SHA) | Expected | Actual | Run | Analysis ID | Recorded reason |
|---|---|---|---|---|---|---|
| A: single minor issue (S1135 TODO) | `eb2ebca` (reverted `82d360e`) | exit 1 minor-issue refusal | r1 wrong-reason binding failure (defect, fixed r2); r3 PASS — rule INACTIVE | 52400562506 / 52404377039 / 52412900827 | not captured (passing legs) | r1: `binding: checkout identity does not match the PR head SHA`; r1-reprove: `condition: new_coverage omitted at 3972 new lines`; r3: passed, new_violations=0 |
| A′: single minor issue (S1128 unused import, DM-7) | `a906f7d` (re-trigger `bc4c448`, reverted `e01eede`) | exit 1 minor-issue refusal | PASS ×2 — rule inert even after DM-8 activation attempt | 52413565972 / 52632864932 | not captured | passed; new_violations=0 → DM-9: offline-only |
| B: accepted-finding concealment | n/a — **skipped hosted** | exit 1 accepted-debt refusal | OFFLINE-ONLY (same profile blocker as A: no active rule can create a synthetic finding to conceal/accept) | n/a | n/a | offline proof: WP02 fixtures + red-first plants cover the `debt:` refusal paths (DM-9/DM-10 lineage) |
| C: missing evidence | induced (control workflow) | exit 1 | `match=True` | 52655221790 | n/a (workflow) | `binding: report-task.txt missing` (mechanism=real-cli) |
| C: stale evidence | induced | exit 1 | `match=True` after DM-11 harness fix (run 1: expectation predates round-2 `binding: workspace HEAD unavailable` in synthetic context — check behaved correctly) | 52655221790 (run 1: 52647808679) | n/a | `binding: analysis is stale (… s old, window 1800 s)` |
| C: mismatched project | induced | exit 1 | `match=True` | 52655221790 | n/a | `binding: report-task.txt dashboard names …, not the expected project` (+ projectKey mismatch) |
| D: omitted metric at fudge boundary | induced | exit 1 | `match=True` | 52655221790 | n/a | `condition: new_coverage omitted at 25 new lines (fudge boundary 20)` (+ duplication) |
| D: omitted metric below boundary | induced | exit 0 + note | `match=True` | 52655221790 | n/a | note recorded (both sides demonstrated, FR-008) |
| D′: always-present omission / component-key mismatch | induced | exit 1 | `match=True` ×2 | 52655221790 | n/a | `condition: always-present condition new_violations is missing`; `… does not match the expected project` |
| Fork promotion | fork PR #78 (branch t023-fork-control) | guard exit 1 before scan | FAILURE at the guard; scan skipped | 52655831174 (draft leg 52655567573) | n/a (fork) | `::error::Sonar evidence unavailable. Configure trusted analysis before promotion.` (FORK=true); no secret value in any log |
| Clean trusted control | `df6ce56` | exit 0 | PASS | 52655369454 | `86d71d9c-d1c8-40a2-accf-19835f6acf8f` | pass log: mode/componentKey/analysisId/ceTaskId + condition lines (safe identifiers) |
| Regression run (SC-002, post-evidence commit) | `851460a` | exit 0 | PASS — `promotion-check: mode=pr … newLines=0` + `Sonar gate passed with zero new issues` (this fill-in commit's own push run is cancelled as superseded — recorded) | [52658100815](https://github.com/Ocelle-HQ/ocelle-pulse/actions/runs/52658100815) | `dc1391c6-3efc-4f6e-9a29-52b4f6a59d39` | pass log (safe identifiers) |

- **C-008 status (recorded)**: fired at T020 r3 (S1135 inactive). Chain: DM-7 (operator chose S1128
  as the control rule) → DM-8 (operator enabled S1128 in the project profile UI; activation attempt
  ineffective — both runs passed with new_violations=0) → DM-9 (minor-issue control OFFLINE-ONLY:
  WP02's 28 red-first plants + CLI fixtures prove the refusal path; hosted limitation documented).
  No profile change was made without owner approval; no genuine finding accepted (C-006).
- **T021 acceptance mechanism**: M-17 fallback not exercised — no synthetic issue could be created
  to accept (profile blocker, DM-9/DM-10 lineage); the concealment refusal path is proven offline
  (WP02 `debt:` fixtures + red-first plants). No token transition was ever attempted.
- **Ordering verifiable from run timestamps**: first failing control (52400562506, 2026-12-28) →
  passing result (52655369454, T024) → regression run 52658100815 (evidence commit `851460a`). The T020 r1
  wrong-reason failure is recorded as a defect + fix (WP02 r2), not as a control outcome.

## Clean trusted control (T024) — SC-001

- SHA: `df6ce568279bf20e134a97bb2d1c16a0954b4ed5` | Analysis ID:
  `86d71d9c-d1c8-40a2-accf-19835f6acf8f` | ceTaskId: `AaLElkYNlzNGYzaWdhsP` | newLines=0
- Gate: overall OK; conditions (pass log):

| metricKey | comparator | errorThreshold | actualValue | status |
|---|---|---|---|---|
| new_reliability_rating | GT | 1 | 1 | OK |
| new_security_rating | GT | 1 | 1 | OK |
| new_maintainability_rating | GT | 1 | 1 | OK |
| new_security_hotspots_reviewed | LT | 100 | 100 | OK |
| new_violations | GT | 0 | 0 | OK |
| new_coverage | LT | 90 | (omitted) | note: omitted below the 20-new-line fudge boundary (0 new Java lines) |
| new_duplicated_lines_density | GT | 3 | (omitted) | note: omitted below the 20-new-line fudge boundary (0 new Java lines) |

- Zero new issues of all severities on new code; zero new accepted debt; hotspots reviewed 100.
  Both coverage/duplication omissions recorded as notes at 0 new Java lines — the DM-6
  (java-lines counter) path proven hosted.

## SC-003 — classpath resolution + inventory

- DEBUG resolution lines present in the T024 scan log for `sonar.java.libraries` and
  `sonar.java.test.libraries`; runner-local paths redacted to entry sources: module classes dirs
  (pulse-domain, pulse-sqlite, pulse-quarkus, pulse-local) + Gradle-cache jars (NFR-002; no
  home-directory paths in committed state).
- Unresolved-import warnings across indexed files: **0**.
- Source-set inventory re-derived at `df6ce56`: **81 tracked Java files** (main 44 / test 35 /
  testFixtures 2); scanner indexed 44 main + 37 test/testFixtures = **81** ✓; origin/main also 81;
  mission Java diff vs main = 0 files. (research.md P2's baseline of 68 is stale — main advanced via
  #73/#76; this evidence re-derives at the final revision as FR-004 requires.)
- `tools/` (tracked Python) + other non-Java: **formally exempt** per DM-3
  (01MAYYQ9M0M30ND2A90E2BC454) — recorded exemption, not silent.

## SC-006 — required checks + branch protection

- Exact required checks: `verify`, `codeql` (ruleset "Protect main"); the SonarQube Cloud promotion
  steps run inside the existing `verify` job — no new required check or ruleset entry (state verified
  2026-12-28, research.md P3; carried in the PR body evidence skeleton).
- Actual branch protection visible to reviewers (P3, 2026-12-28): PR required, 0 required approvals
  (BD-3), stale-review dismissal on push, thread resolution required, extra approval for
  unattributed changes, required checks `verify` + `codeql`, non-fast-forward, deletion blocked, no
  bypass actors.
- Prior gate retained throughout (C-003): confirmed — no gate/ruleset/weakening change at any step.

## FR-010 / SC-005 — cost measurement

| Stage | Elapsed | Runner time | Charter target | Within? |
|---|---|---|---|---|
| Draft `eb2ebca` era (T019, run 52400172389) | 82 s | 1.37 min | ≤300 s / ≤10 min | within |
| Ready `df6ce56` (T024, 52655369454 + 52655369437) | 153 s | 4.57 min | ≤720 s / ≤30 min | within |

- Spending-cap lineage: DM-1 (~8 runs, proceed) → DM-4 (raised to 10) → DM-10 (raised to 14; T021
  offline-only) → DM-11 (raised to 16; T022 fix-rerun). Actual hosted runs: 14 Pulse CI branch runs
  (T019 draft; cancelled draft-era 52400550991 (`f9404f3`, superseded seconds later by the T020
  push — immaterial spend ≈ 0 runner-min); T020 ×2; build-fail; r3-fix; S1128 ×2; green-leg;
  trigger-push; fix-push cancelled; revert-push/T024; fork-draft; fork-ready) + 2 pg-control runs +
  Security runs per push (the two evidence-commit runs 52658100815 + 52658484656 are recorded in
  the regression row). Superseded runs cancelled by concurrency (52400550991, 52655228947 recorded).
  Cap-16 holds under any reading. Gaps vs charter targets: none.

## Operator decisions (all resolved; records in the coord worktree decisions/)

| DM | ULID | Answer |
|---|---|---|
| DM-1 | 01MAYYQ7F4SF6FS9Q8D9ZH54C6 | proceed — cap in effect (~8 hosted runs) |
| DM-2 | 01MAYYQ8PSYDRV4WKR22G7Z194 | authorize — maintainer-account fork, draft PR, closed after evidence |
| DM-3 | 01MAYYQ9M0M30ND2A90E2BC454 | exempt — formal recorded exemption for tools/ + non-Java |
| DM-4 | 01MAZCBEQVMG80F7VYSFYQT2J7 | proceed-10 — cap raised to 10 runs |
| DM-5 | 01MAZCBFMK2NH86F0TPRXDM7B0 | authorize — draft-to-ready for guard-exit evidence; fork closed+deleted after |
| DM-6 | 01MAZG9YFSX1PJC1484X6V2Q5B | java-lines — fudge counter counts new Java-source lines only (spec erratum 793aae9; WP02 r3) |
| DM-7 | 01MAZHQ9M78320JN92HBHCFVNN | s1128 — unused-import control, self-verifying from the run's scan log |
| DM-8 | 01MB1ZHN439CE5E60N36JK06YN | enable-s1128 — operator enables in project profile UI; control re-run |
| DM-9 | 01MB25XDD9BRB7X2ERRA449GPA | offline — minor-issue refusal proven offline (WP02 fixtures); hosted limitation documented |
| DM-10 | 01MB262XR6BQJBEAN0WH96WNGV | raise14 — cap 14; T021 offline-only (profile blocker); T022+T023+T024 hosted |
| DM-11 | 01MB294YM819JSS0T5721K221A | fix-rerun — T022 stale expectation updated; re-run; cap raised to 16 |

## Generated-with deviation (recorded)

The ground rules end PR bodies with the harness-provided generated-with line. No harness line
exists in this environment; the PR body instead carries the `Co-authored-by` attribution trailer
verbatim (never invented). Recorded here as a deviation.

## Sanitization statement (NFR-002)

No secret value appears in this file, any run excerpt or the PR body; log excerpts carry safe
identifiers only (componentKey, analysisId, ceTaskId, SHAs, metric names/numbers, run URLs); the
offline suite's token canary never appears; no local-user home paths (runner paths redacted to
entry counts/sources); the fork run exposed no credentials (GitHub withholds org secrets on fork
pull_request events; the guard exited before any scan).

## Disposal record (N-4 / M-05)

Control commits and the control workflow are disposable and never merged: T020 S1135 `eb2ebca`
reverted in `82d360e`; T020 S1128 `a906f7d` (+ tree-neutral re-trigger `bc4c448`) reverted in
`e01eede`; T022 workflow `63d08c0` + trigger `b143c4e` + harness fix `040c907` removed by revert
`df6ce56` (tree identical to `e01eede` — verified `git diff` empty). Fork PR #78 closed + fork
MOES-Media/ocelle-pulse deleted (verified 404). No genuine finding accepted; no production issue
modified (C-006/BD-8).