# Tasks: Verify promotion gates and zero new Sonar issues (Ocelle-HQ/ocelle-pulse#16)

**Mission**: `promotion-gates-01MAYK8Z` | **Branch**: `pulse/promotion-gates` | **Date**: 2026-12-28
**Spec**: [spec.md](spec.md) (R6 PASS f7a2201; amended d221ac0 — FR-003 args-only) | **Plan**: [plan.md](plan.md) (R6 PASS, 80a31f3)

## Summary

Five work packages translate IC-01..IC-06: a gating probe (WP01), the hardened promotion check with
offline fixtures (WP02), Gradle classpath export + scanner supply (WP03), contributor guidance (WP04),
and the hosted controls + evidence record (WP05). Operator decisions are all resolved (see Decisions)
— no operator work remains as WPs.

## Decisions (resolved — Decision Moments)

| DM | Question | Answer | ULID |
|---|---|---|---|
| DM-1 | CI spending cap confirmed for ~8 hosted runs? | proceed — cap in effect | 01MAYYQ7F4SF6FS9Q8D9ZH54C6 |
| DM-2 | Authorize genuine fork PR for the end-to-end FR-006 demo? | authorize — maintainer-account fork, draft PR, closed after evidence | 01MAYYQ8PSYDRV4WKR22G7Z194 |
| DM-3 | FR-004 tools/ non-Java: analyze or exempt? | exempt — formal recorded exemption; closes AC(1) with the inventory comparison | 01MAYYQ9M0M30ND2A90E2BC454 |
| DM-4 | WP05 hosted-run budget ~10 vs DM-1's ~8 cap? | proceed — cap raised to 10 runs (~25 runner-min); superseded runs cancelled | 01MAZCBEQVMG80F7VYSFYQT2J7 |
| DM-5 | T023 fork PR draft-to-ready conversion for guard evidence? | authorize — convert, capture, close + delete fork immediately after | 01MAZCBFMK2NH86F0TPRXDM7B0 |
| DM-6 | Fudge-boundary counter: all diff lines fail the clean control on a legitimate omission? | java-lines — count only new Java-source lines in the analyzed source sets | 01MAZG9YFSX1PJC1484X6V2Q5B |
| DM-7 | S1135 inactive in the project profile (C-008 fired at T020 r3). Which rule for the single-minor-issue control? | s1128 — unused-import control, self-verifying from the run's scan log | 01MAZHQ9M78320JN92HBHCFVNN |
| DM-8 | S1128+S1135 inactive. Operator enables java:S1128 in the project quality profile (UI), then control A re-runs? | enable-s1128 — operator enables via UI; orchestrator re-runs control A | 01MB1ZHN439CE5E60N36JK06YN |
| DM-9 | S1128 inert after the activation attempt; one run left for T024. Minor-issue control offline-only? | offline — minor-issue refusal proven offline (WP02 fixtures); hosted limitation documented | 01MB25XDD9BRB7X2ERRA449GPA |
| DM-10 | Remaining rounds T022/T023/T024 need ~4–5 runs; cap is 10. Raise? | raise14 — cap 14 runs; T021 offline-only (profile blocker); T022+T023+T024 hosted as planned | 01MB262XR6BQJBEAN0WH96WNGV |
| DM-11 | T022 stale-evidence match=False (control script predates round-2 workspace check). Fix + re-run? | fix-rerun — update the stale expectation (allow workspace-HEAD reason in synthetic context), re-run; cap raised to 16 | 01MB294YM819JSS0T5721K221A |

## Rulings

- **Model tier**: the ground-rule routing table names Sonnet/Opus seats; this machine exposes one
  configured tier (`spark/Qwen4-35B-A3B:high`), so every WP's `model` is that tier and every squad
  seat ran on it. Recorded departure per the ocelle ground rules (same ruling as spec/plan squads).
- **Fork demo form**: a genuine fork PR is the only faithful end-to-end FR-006 demonstration (plan
  squad M-04, source-verified); offline guard-logic tests are cited alongside, never instead.
- **Supply channel**: scan-action `args` only (plan squad M-16); env-placeholder dropped (silent-
  degradation trap).
- **Fudge counter (DM-6 erratum)**: coverage/duplication omission fails closed only at ≥20 new
  Java-source lines in the analyzed source sets (control run 52404377039: the 3972-line all-file diff
  is docs/Python/fixtures; Sonar legitimately omits new_coverage with no new Java code).

## Subtask Index

| ID | Description | WP | Parallel |
|---|---|---|---|
| T001 | Author dispatch-only probe.yml (safe identifiers only) | WP01 | ✔ (with WP03, wave 0) |
| T002 | Local checks + push + dispatch probe | WP01 | ✔ (with WP03, wave 0) |
| T003 | Capture run log; determine PR-vs-branch keying + token capability | WP01 | ✔ (with WP03, wave 0) |
| T004 | Record P6; remove probe.yml; re-check | WP01 | ✔ (with WP03, wave 0) |
| T005 | Import-safe refactor of ci/sonar.py | WP02 | — (wave 1, after WP01) |
| T006 | Binding by construction — PR-event mode | WP02 | — (wave 1, after WP01) |
| T007 | Binding by construction — non-PR mode + push counter | WP02 | — (wave 1, after WP01) |
| T008 | Condition evaluation (always-present + fudge omission + accepted debt) | WP02 | — (wave 1, after WP01) |
| T009 | Safe-identifier logging only | WP02 | — (wave 1, after WP01) |
| T010 | Offline fixture suite (all refusal paths, both fudge sides) | WP02 | — (wave 1, after WP01) |
| T011 | Red-first evidence capture | WP02 | — (wave 1, after WP01) |
| T012 | Gradle root classpath export task | WP03 | ✔ (with WP01, wave 0) |
| T013 | ci.yml export step (frozen name/shape) | WP03 | ✔ (with WP01, wave 0) |
| T014 | args wiring (libraries + test.libraries + DEBUG) | WP03 | ✔ (with WP01, wave 0) |
| T015 | Local verification vs P1 counts | WP03 | ✔ (with WP01, wave 0) |
| T016 | CHANGELOG Unreleased entry | WP04 | — (wave 2) |
| T017 | README maintainer-setup + small-diff wording | WP04 | — (wave 2) |
| T018 | Docs verification + rebase note | WP04 | — (wave 2) |
| T019 | Draft PR + draft-run measurement | WP05 | — (wave 3, after WP04) |
| T020 | Negative control A: single minor issue | WP05 | — (wave 3, after WP04) |
| T021 | Negative control B: accepted-finding concealment | WP05 | — (wave 3, after WP04) |
| T022 | Negative controls C/D: missing/stale/mismatched/omitted-metric evidence | WP05 | — (wave 3, after WP04) |
| T023 | Fork control (authorized fork PR) | WP05 | — (wave 3, after WP04) |
| T024 | Clean trusted control on final SHA + inventory comparison | WP05 | — (wave 3, after WP04) |
| T025 | Assemble evidence.md | WP05 | — (wave 3, after WP04) |

Parallel marks follow lanes.json `parallel_group` (earliest-start, dependency-derived); dispatch is
ready.py-driven.

## Work Packages

### WP01 — PR-analysis recording probe (gating diagnostic)

- **Goal**: determine how SonarQube Cloud records PR vs branch analyses and what the token can do;
  result fixes WP02's binding fields. Prompt: [tasks/WP01-pr-analysis-probe.md](tasks/WP01-pr-analysis-probe.md)
- **Subtasks**: T001–T004 (tracked via `spec-kitty agent tasks mark-status`)
- **Priority**: High (gates WP02). **Independent test**: P6 recorded in research.md.
- **Dependencies**: none (first). **Risks**: token hygiene; actionlint on the mission PR itself.
- **Parallel**: with WP03 (lanes.json wave 0; gates WP02's binding fields).

### WP02 — Promotion check hardening + offline fixtures

- **Goal**: fail-closed binding-by-construction evaluator + full condition enforcement + offline
  refusal-path suite. Prompt: [tasks/WP02-promotion-check-hardening.md](tasks/WP02-promotion-check-hardening.md)
- **Subtasks**: T005–T011. **Priority**: High. **Independent test**: `python3 -B -m unittest discover -s ci` green.
- **Dependencies**: WP01 (binding fields). **Risks**: API shape drift; counter confusion (carried item 7).
- **Parallel**: after WP01 approval (lanes.json wave 1).

### WP03 — Gradle classpath export + scanner supply

- **Goal**: classpath entries reach the analyzer via `args`; resolution proven from the DEBUG log line.
  Prompt: [tasks/WP03-classpath-export-supply.md](tasks/WP03-classpath-export-supply.md)
- **Subtasks**: T012–T015. **Priority**: High. **Independent test**: export counts match P1; checks pass.
- **Dependencies**: none for authoring; hosted proof rides WP05. **Risks**: ci.yml freeze; #49 collision (BD-4).
- **Parallel**: with WP01 (lanes.json wave 0).

### WP04 — Contributor guidance (CHANGELOG + README)

- **Goal**: document the new promotion behavior + small-diff handling.
  Prompt: [tasks/WP04-contributor-guidance.md](tasks/WP04-contributor-guidance.md)
- **Subtasks**: T016–T018. **Priority**: Medium. **Independent test**: validate.py clean; style match.
- **Dependencies**: WP02, WP03 (describe shipped behavior). **Risks**: CHANGELOG rebase (#76/#73).
- **Parallel**: wave 2 (after WP02/WP03).

### WP05 — Hosted controls + evidence record

- **Goal**: negative controls red-first, fork demo, clean trusted control on the final SHA, evidence
  bound to tested commits. Prompt: [tasks/WP05-hosted-controls-evidence.md](tasks/WP05-hosted-controls-evidence.md)
- **Subtasks**: T019–T025. **Priority**: High. **Independent test**: evidence.md complete + sanitized.
- **Dependencies**: WP01, WP02, WP03, WP04 (final-SHA ordering). **Risks**: wrong-reason failures;
  token capability fallback. **Parallel**: wave 3 (after WP04).

## Orchestration Rules (ocelle ground rules)

- Subagents never commit/push/write GitHub; the orchestrator commits after scopecheck + keycheck
  (`~/.agents/skills/ocelle-implement/scripts/`). Commit trailer:
  `Co-authored-by: MOES-Media <noreply@github.com>`.
- Hand-back point: each WP's implementer returns a diff + hand-back notes (evidence for T011/T019+);
  the orchestrator reviews, commits, then dispatches the independent reviewer.
- Hosted actions only within the confirmed spending cap; cancel superseded runs.
- Synthetic control data only; never accept genuine findings; control commits never merge.
- Recorded OC_ALLOW allowances (scopecheck): WP01 → `kitty-specs/promotion-gates-01MAYK8Z/research.md`
  (P6 recording; owned_files stays probe.yml-only — the validator bans kitty-specs paths in
  code_change owned_files); WP05 → disposable control commits + the temporary control workflow
  (each reverted before the next control and before T024's final SHA).
  WP05 exact scopecheck allowances (per disposable commit; `OC_ALLOW` env value — verified against
  the executed commits):
  - synthetic control commits + reverts (T020: `eb2ebca`/`82d360e`, `a906f7d`/`e01eede`):
    `OC_ALLOW="pulse-domain/src/main/java/dev/ocelle/pulse/domain/Session.java"`
  - control workflow commits + revert (T022: `63d08c0`, `b143c4e`, `040c907`, `df6ce56`):
    `OC_ALLOW=".github/workflows/pg-control.yml"`
  - tasks.md recording commit (this bullet): `OC_ALLOW="kitty-specs/promotion-gates-01MAYK8Z/tasks.md"`
  - WP05 activity-log/evidence commit (WP file out of map; evidence.md is owned_files — no
    allowance): `OC_ALLOW="kitty-specs/promotion-gates-01MAYK8Z/tasks/WP05-hosted-controls-evidence.md"`
  - the T021-era re-trigger empty commit (`bc4c448`) stages no path: scopecheck passes without OC_ALLOW.
  T022 mechanism deviation (P6-style, recorded): `workflow_dispatch` 404s on a non-default branch,
  so the temporary push trigger (`branches: [pulse/promotion-gates]`, `paths: [pg-control.yml]`) was
  added as a separate commit (`b143c4e`) and left with the file (revert `df6ce56`).
## Operator Steps (list — all resolved)

1. ~~Confirm CI spending limit~~ → DM-1 proceed.
2. ~~Authorize fork PR~~ → DM-2 authorize.
3. ~~tools/ non-Java decision~~ → DM-3 exempt.

No operator steps remain for implementation unless T020's profile-activation fallback fires
(java:S1135 not active in the project profile) — then a new Decision Moment is required (owner
approval, C-008; plan carried item 4).