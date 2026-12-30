---
work_package_id: WP05
title: Hosted controls + evidence record
dependencies:
- WP01
- WP02
- WP03
- WP04
requirement_refs:
- FR-004
- FR-006
- FR-007
- FR-009
- FR-010
planning_base_branch: pulse/promotion-gates
merge_target_branch: pulse/promotion-gates
branch_strategy: Planning artifacts for this mission were generated on pulse/promotion-gates. During /spec-kitty.implement this WP may branch from a dependency-specific base, but completed changes must merge back into pulse/promotion-gates unless the human explicitly redirects the landing branch.
subtasks:
- T019
- T020
- T021
- T022
- T023
- T024
- T025
phase: Phase 5 - Controls
history:
- timestamp: '2026-12-28T18:33:31Z'
  agent: system
  action: Prompt generated via tasks phase
agent_profile: debugger-debbie
authoritative_surface: kitty-specs/promotion-gates-01MAYK8Z/
create_intent:
- kitty-specs/promotion-gates-01MAYK8Z/evidence.md
execution_mode: planning_artifact
model: spark/Qwen4-35B-A3B:high
owned_files:
- kitty-specs/promotion-gates-01MAYK8Z/evidence.md
role: investigator
tags: []
tracker_refs: []
---

## ⚡ Do This First: Load Agent Profile

Load the `debugger-debbie` profile and apply its clauses. Then read: plan.md (IC-04/IC-06 + carried
items), spec.md (FR-004/006/007/009/010, SC-001/002/005/006), tasks.md Decisions (resolved DMs),
research.md (P4/P6), and WP01's P6 result (token capability).

# Objective

Prove the hardened check end-to-end on the hosted platform: every negative control fails closed for
the RECORDED reason (red-first), the fork control demonstrates credential-free isolation, and one
clean trusted control passes on the final revision — with all evidence bound to the tested commit.
Synthetic data only; never accept genuine findings; never merge a control commit.

# Context

- Operator decisions (resolved): spending cap confirmed (proceed); fork PR authorized (maintainer
  account, draft PR, closed after evidence); tools/ formally exempt.
- Controls run on the mission branch's PR (trusted analyses only run on PRs). Ordering is mandated:
  fail-first → pass → regression (US3 Independent Test / SC-002 ordering).
- Synthetic commits must be hygiene-clean (SPDX header, no tabs, no coverage impact) — validate.py +
  jacoco run BEFORE the Sonar steps; a control that fails upstream fails for the wrong reason.
- Concealment control: transitioning a synthetic issue to ACCEPTED needs "Administer Issues"; use
  WP01's token-capability result — if the token cannot transition, record a maintainer UI step as the
  acceptance mechanism (M-17 fallback).
- The fork PR is throwaway: closed after evidence capture; no secrets exposed (GitHub withholds
  secrets on fork pull_request events); no code merged.

# Subtasks

T019 — Push the mission branch; open a DRAFT PR (the Closes #16 line goes in the body at land time —
the draft PR body may carry the evidence skeleton). Capture the draft CI run; measure elapsed/runner
minutes via `python3 tools/ci_minutes/report.py draft <runId> <runId>`; compare against the charter
target (≤5 min / 10 runner-min). Record in evidence.md.

T020 — Negative control A (single minor issue): commit a hygiene-clean minor finding (java:S1135 TODO
tag candidate — confirm activation from the control's own scan log; if the rule is not active in the
project profile, record that and use the profile-activation fallback per carried item 4 — profile
activation requires owner approval via a new Decision Moment, C-008). Mark the PR ready; capture the
run: promotion must FAIL with the recorded reason (new minor issue on new code). Record run link +
reason + SHA. Revert the synthetic commit before the next control (N-4: an open synthetic issue would
confound later controls' recorded reasons).

T021 — Negative control B (accepted-finding concealment): introduce a synthetic issue as a
comment-only TODO edit in an existing hygiene-clean .java file (coverage-neutral; jacoco 0.90
LINE/BRANCH safe), transition it to ACCEPTED via the mechanism from WP01's token check (or record the
maintainer UI step), re-run: promotion must FAIL (accepted new-code issue ≠ zero). Record. Revert the
synthetic commit before the next control (N-4).

T022 — Negative controls C/D (missing / stale / mismatched / omitted-metric evidence): a hosted run
cannot induce these by commit content alone (the scan step always writes a fresh same-job
report-task.txt; a failed scan skips the check step — wrong-reason failure), so the mechanism is a
temporary dispatch-only control workflow (WP01 probe pattern) that runs ci/sonar.py against induced
inputs and records the check's refusal; it is removed after capture and its OC_ALLOW allowance is
recorded in tasks.md Orchestration Rules. Offline equivalents from WP02's suite are cited alongside,
never instead. Promotion must fail closed with the recorded reason for each. Record. Revert any
synthetic surface before the next control (N-4).

T023 — Fork control (authorized): fork the repo under the maintainer account; open a DRAFT PR from
the fork with a trivial change; capture: the "Require Sonar configuration for promotion" step exits 1
(FORK=true) BEFORE any scan, and no secrets are available to the fork run. Close the fork PR + delete
the fork after evidence capture. Record run link + step outcome.

T024 — Clean trusted control on the FINAL revision: the final mission commit (after WP04 — the
WP04→WP05 dependency edge guarantees the lane contains it); capture the ready PR run: zero new issues
of all severities on new code, all contributing source sets analyzed — derive the source-set
inventory (research P2 + final re-derivation) and compare with the scanner's analyzed sources
(FR-004(a); tools/ exemption recorded per the resolved DM); record analysis ID + gate conditions +
the DEBUG resolution lines for `sonar.java.libraries`/`sonar.java.test.libraries` and the
unresolved-imports/types count (SC-003) + elapsed/runner minutes vs the ready target (≤12 / 30).

T025 — Assemble evidence.md: commands, fixture versions, sanitized run links, SHAs, analysis IDs,
gate conditions, the SC-003 resolution lines + unresolved-imports count, exact required checks
(`verify`, `codeql`) + actual branch-protection state visible to reviewers (SC-006; carried in the
T019 PR-body evidence skeleton), ci_minutes numbers, DM references, control outcomes — all bound to
the tested commits. Redact anything secret-adjacent (NFR-002). This file is the PR-body evidence
source.

# Branch Strategy

Planning branch and merge target: `pulse/promotion-gates`. Control commits and the temporary control
workflow are disposable and live on the mission branch only: each is reverted before the next control
and before T024's final SHA (N-4 / M-05); the orchestrator commits evidence.md after scope + key
checks. OC_ALLOW allowances for these disposable surfaces are recorded in tasks.md Orchestration
Rules.

# Definition of Done

- Every negative control recorded red with its reason; fork control recorded; clean control green on
  the final SHA with inventory comparison.
- evidence.md complete and sanitized; ci_minutes numbers recorded against both charter targets.
- Fork PR closed + fork deleted; no control commit merged; no genuine findings accepted.

# Risks

- A control failing for the wrong reason (upstream gauge) — hygiene-clean synthetic commits only.
- Token capability for ACCEPTED transitions unverified until WP01 — fallback recorded, not improvised.
- Runner-minute spend: ~8 hosted runs confirmed; cancel superseded runs promptly.

# Reviewer Guidance

Check: ordering fail-first→pass→regression; every refusal has run link + reason + SHA; fork evidence
shows the guard exiting before the scan; evidence sanitized; tools/ exemption cited from the DM record.

# Activity Log

## 2026-12-28 — WP05 implementer (preparation round; hosted execution handed back)

- **Files changed**: none in the repo except this Activity Log. Preparation artifacts authored in
  scratch `/tmp/bsk-pg-impl/` (prefix `pg-wp05-`): control workflow
  (`pg-wp05-control-workflow.yml`), trigger patch (`pg-wp05-control-trigger.patch`), control +
  revert patches (`pg-wp05-t020-control.patch`, `pg-wp05-t020-revert.patch`,
  `pg-wp05-t021-control.patch`, `pg-wp05-t021-revert.patch`), OC_ALLOW lines
  (`pg-wp05-ocallow.md`), PR-body skeleton (`pg-wp05-pr-body.md`), evidence template
  (`pg-wp05-evidence-template.md`), hosted sequence plan (`pg-wp05-sequence-plan.md`).
- **Gates run (offline, on the prepared artifacts)**: `actionlint` on the control workflow →
  clean; embedded Python compile + full offline dry-run in a scratch copy (dummy token, no
  network) → all 7 induced cases `match=True`, offline suite `Ran 29 tests … OK`, verdict green,
  exit 0; `git apply --check` + apply + revert for both control patches → revert restores
  `Session.java` byte-identical (`cmp` clean); trigger patch applies and actionlints clean after.
- **Red-first evidence**: the control workflow's dry-run shows each induced input refused for its
  recorded reason (missing-report-task `binding: report-task.txt missing`; stale
  `binding: analysis is stale (… s old, window 1800 s)`; mismatch `… does not match the expected
  project`; omitted-metric `condition: new_coverage omitted at 25 new lines (fudge boundary 20)`
  with the 19-line note on the other side; always-present omission; component-key mismatch). The
  hosted red runs are the orchestrator's rounds (T020–T024).
- **Regression-coverage evidence**: no assertions changed or removed in this round (preparation
  only; WP02's 29-test suite is cited, untouched, and re-run by the control workflow).
- **Interpretations recorded**: (1) T024's clean control binds to the final *implementation* SHA
  (tree identical to post-WP04 after reverts); the evidence.md commit is docs-only and its run is
  the SC-002 regression leg. (2) T021 uses two synthetic TODO issues (B1 accepted via maintainer UI
  per M-17/P6, B2 left open) to satisfy spec AS2 "accepted + separate new debt". (3) The T023 fork
  PR needs the ready conversion for the guard-exit evidence (a draft PR skips the guard); DM-2's
  draft wording is honored by immediate close — flagged for the operator. (4) Run budget ~10 vs
  DM-1's "~8 confirmed" — flagged at Round-0 hand-back. (5) C-008 stop gate: if T020's run passes,
  java:S1135 is inactive → STOP, new DM required.

## 2026-12-30 — WP05 implementer (evidence assembly; hosted rounds T019–T024 complete)

- **Files changed**: `kitty-specs/promotion-gates-01MAYK8Z/evidence.md` (owned_file — assembled
  from the preparation-round template with the orchestrator's verified captures); this Activity Log;
  `tasks.md` (OC_ALLOW recording bullets verified against the executed commits + T022
  mechanism-deviation note; the earlier generic duplicate bullet removed).
- **Round summary (bound to tested commits)**: T019 draft 52400172389 (82 s / 1.37 runner-min,
  within target). T020: r1 52400562506 wrong-reason binding failure (round-1 defect, fixed by WP02
  r2 `aa4ae8f`/`965437a`, proven by 52404377039 → DM-6 finding, erratum `793aae9`, WP02 r3
  `125095d`/`e976413`); build-fail 52412682306 (status.json contamination, fixed `7900e07`); r3
  52412900827 PASS → S1135 INACTIVE → **C-008 fired**; S1128 attempts 52413565972 + 52632864932
  PASS (DM-8 activation ineffective) → DM-9 offline-only; green regression leg 52647195591. T021
  skipped hosted (profile blocker; DM-9/DM-10 lineage; offline `debt:` proofs). T022: 52647808679
  6/7 (stale expectation predates round-2 workspace check — check correct; STOP → DM-11) →
  52655221790 7/7 + verdict green; superseded 52655228947 cancelled. T023: fork draft 52655567573
  (all Sonar steps skipped) → ready 52655831174 guard exit 1 before scan, no secrets; PR #78 closed,
  fork deleted (404). T024: 52655369454 + Security 52655369437 on `df6ce56` — analysisId
  `86d71d9c-d1c8-40a2-accf-19835f6acf8f`, ceTaskId `AaLElkYNlzNGYzaWdhsP`, newLines=0, both
  omissions noted at 0 new Java lines (DM-6 path proven hosted); inventory 81 files (44/35/2)
  matched; SC-003 resolution lines present, 0 unresolved imports; 153 s / 4.57 runner-min within
  target. Run lineage: DM-1 ~8 → DM-4 10 → DM-10 14 → DM-11 16; 14 Pulse CI branch runs (incl.
  cancelled 52400550991) + 2 pg-control + Security per push.
- **Gates**: this round wrote docs only. Correction (review cycle 1): the earlier claim of "gates
  verified green in the preparation round at the same tree" was FALSE — WP02 r2/r3, the DM-6
  erratum (793aae9) and 7900e07 merged between the preparation round (12-28) and the evidence
  assembly (12-30); the suite count moved 29→36→40. Gates were re-verified at the tested/assembly
  tree (reviewer re-ran them): 40 tests OK, validate.py rc=0, check-tools.sh rc=0. The prep-round
  entry's "Ran 29 tests" above is historically accurate for its own tree and stays.
- **Red-first evidence**: hosted reds are the T020/T022/T023 run links above (each refusal recorded
  with reason + SHA in evidence.md); offline red-first plants remain WP02's.
- **Regression-coverage evidence**: none (no assertions changed; WP02 suite untouched).
- **Interpretations**: T024 binds to the final implementation SHA (tree == `e01eede`, verified
  `git diff` empty); the evidence commit's run is the SC-002 regression leg; generated-with line
  does not exist in this harness → Co-authored-by trailer verbatim (deviation recorded in
  evidence.md); research.md P2's 68-file baseline is stale (main advanced via #73/#76) — inventory
  re-derived at the final revision per FR-004.