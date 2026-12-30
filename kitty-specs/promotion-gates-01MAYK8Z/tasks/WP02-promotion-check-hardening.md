---
work_package_id: WP02
title: Promotion check hardening + offline fixtures
dependencies:
- WP01
requirement_refs:
- FR-001
- FR-002
- FR-005
- FR-008
planning_base_branch: pulse/promotion-gates
merge_target_branch: pulse/promotion-gates
branch_strategy: Planning artifacts for this mission were generated on pulse/promotion-gates. During /spec-kitty.implement this WP may branch from a dependency-specific base, but completed changes must merge back into pulse/promotion-gates unless the human explicitly redirects the landing branch.
subtasks:
- T005
- T006
- T007
- T008
- T009
- T010
- T011
phase: Phase 2 - Promotion check
history:
- timestamp: '2026-12-28T18:33:31Z'
  agent: system
  action: Prompt generated via tasks phase
agent_profile: implementer-ivan
authoritative_surface: ci/
create_intent:
- ci/test_sonar.py
execution_mode: code_change
model: spark/Qwen4-35B-A3B:high
owned_files:
- ci/sonar.py
- ci/test_sonar.py
- ci/fixtures/**
role: implementer
tags: []
tracker_refs: []
---

## ⚡ Do This First: Load Agent Profile

Load the `implementer-ivan` profile and apply its clauses. Then read: plan.md (IC-02 + carried
items 6/7), spec.md (FR-001/002/005/008, US1, SC-002/SC-004, Edge Cases), research.md (P3/P4/P5/P6),
and the current `ci/sonar.py` + `ci/sonar_failure.py` (the `add_unredirected_header` pattern).

# Objective

Turn `ci/sonar.py` into a fail-closed promotion evaluator: binding-by-construction, full condition
set with the fudge-aware omission rule, independent accepted-debt check, safe-identifier logging —
plus an offline regression suite covering every refusal path. The prior gate stays in force until
this check is proven (C-003); this WP only changes the check, never the live gate.

# Context

- Live gate (P4): seven conditions — new_reliability/new_security/new_maintainability_rating GT 1,
  new_coverage LT 90, new_duplicated_lines_density GT 3, new_security_hotspots_reviewed LT 100,
  new_violations GT 0. Always-present set: 3 ratings + hotspots-reviewed + new_violations.
  Coverage/duplication appear from 20 new lines up (fudge factor).
- `ce/task` has no revision field (P5) → binding by construction, per P6's keying result.
- Accepted debt is NOT a gate condition → enforce independently: `api/issues/search` with
  `issueStatuses=ACCEPTED` + `sinceLeakPeriod=true`; new-code accepted issues must be 0.
- Fixtures must NOT be tracked `*.json` (validate.py JSON-parses every tracked *.json) → use
  `.payload` extension or generated-untracked fixtures.
- `ci/sonar.py` currently executes at import time (module-level file read + network) → refactor
  import-safe (main guard + function split) so tests can import decision logic.

# Subtasks

T005 — Import-safe refactor: split `ci/sonar.py` into pure decision functions (input: parsed gate
JSON, task fields, event context; output: pass/fail + reasons) and an I/O shell (fetch, log, exit).
Preserve current push-to-main behavior exactly (no PR-context demand on push events). Suite runnable
via `python3 -B -m unittest discover -s ci`.

T006 — Binding by construction, PR-event mode: require fresh same-job `report-task.txt` (parse
dashboard URL + taskId), `ce/task` status SUCCESS, componentKey match against the expected project
key, PR event context (per P6's recording model), checkout identity (GITHUB_SHA / event SHA), and a
freshness window. Any failure → exit non-zero with the recorded reason (fail closed, NFR-001).

T007 — Binding by construction, non-PR mode: bind by componentKey + SUCCESS + freshness + condition
set; NO PR-context demand. The fudge rule's new-lines counter uses the push event's commit range
(event.before..event.after); if the range is unavailable, fail closed with a recorded reason.

T008 — Condition evaluation: enforce the always-present set independently of ratings; fudge-aware
omission rule for coverage/duplication (omission is tolerated only below the 20-new-lines boundary,
counted from the PR diff / push range — NOT from Sonar's new-lines-to-cover counter); accepted-debt
check via `issues/search` (issueStatuses=ACCEPTED, sinceLeakPeriod=true) → zero on new code.
Zero new issues of ALL severities on new code (not just new_violations): use `issues/search`
issueStatuses=OPEN + sinceLeakPeriod on the PR analysis component.

T009 — Logging hygiene: log only safe identifiers (componentKey, analysisId, condition keys/values,
reasons). Never the token, never auth headers, never full raw payloads that could embed secrets.

T010 — `ci/test_sonar.py`: offline fixtures for every FR-005 refusal path — missing report-task.txt,
incomplete ce/task, stale report, componentKey mismatch, omitted-metric (both sides of the fudge
boundary: <20 and ≥20 new lines), accepted-debt present, new issues present, rating regression — plus
a passing-path fixture (valid, complete, fresh bound evidence → exit 0 — US1 AS5). Fixtures as
`.payload` files under `ci/fixtures/` (covered by owned_files). Deterministic, no network.

T011 — Red-first evidence: run the suite; record for each refusal path the test name + the check's
exit reason, bound to the commit under test (record the SHA in the WP hand-back notes for the
evidence table).

# Branch Strategy

Planning branch and merge target: `pulse/promotion-gates`. Work in the lane worktree; orchestrator
commits after scope + key checks.

# Definition of Done

- `python3 -B -m unittest discover -s ci` green; every refusal path has a test; the US1 AS5 passing
  path has a passing fixture with an identifier-only logging assertion (T009).
- Push-to-main behavior preserved (non-PR mode passes with the current gate shape).
- No tracked `*.json` fixtures; no secret material in code or logs.
- ci.yml untouched (the check is invoked by the existing step; step name/shape frozen, C-004).

# Risks

- API shape drift: read conditions from the live gate response (top-level `newCodePeriod` is null,
  P4) — never assume top-level metric blocks.
- Counter confusion: the fudge rule counts DIFF new lines; Sonar's coverage condition uses
  new-lines-to-cover — do not conflate (carried item 7).
- Do not weaken the prior gate: ci.yml keeps calling the same step name until WP05 proves this check.
- #76 touches ci/validate.py (plan-squad carried item 4): if #76 lands before WP02, re-check
  validate.py's tracked-`*.json` parsing behavior before relying on the `.payload` fixture form.

# Reviewer Guidance

Check: every FR-005 refusal path has a red-first test; binding fields match P6; no network in tests;
no tracked *.json; logging is identifier-only; push-mode preserved.
## Activity Log

### 2026-12-28 — WP02 implementation (implementer, lane-b worktree)

**Files changed** (all owned; out-of-map: none):
- `ci/sonar.py` (modified): import-safe refactor (T005) — pure decision functions
  (`binding_reasons`, `condition_reasons`, `debt_reasons`, `count_new_lines`,
  `parse_timestamp`, `safe`, `issue_total`) + I/O shell (`main(now=None)` behind
  `sys.exit(main())` guard); binding-by-construction PR-event mode (T006) and
  non-PR push mode (T007); condition evaluation with always-present set +
  fudge-aware omission + independent accepted-debt/open-issue checks (T008);
  identifier-only logging via the `safe()` whitelist, token via
  `add_unredirected_header` (T009). Pre-hardening refusal reason for
  `new_violations` kept verbatim (`LEGACY_VIOLATIONS_REASON`).
- `ci/test_sonar.py` (new): 29 offline tests, no network (decision functions take
  parsed payloads + injected clock; CLI tests mock `sonar.read`/`sonar.count_new_lines`).
- `ci/fixtures/` (new): 17 `.payload` fixtures (report-task ×2, ce/task ×5,
  project_status ×5, issues ×4, event ×2). No tracked `*.json`.
- `ci.yml` untouched (C-004); `sonar_failure.py` untouched.

**Gates** (lane HEAD `57a942a94f646bead6d7693e529c338e2e84e8e6`, changes uncommitted
for orchestrator commit):
- `python3 -B -m unittest discover -s ci` → Ran 29 tests, OK.
- `bash ci/check-tools.sh` → actionlint + oasdiff, no findings, rc=0.
- `python3 ci/validate.py` → rc=0.

**#76 re-check (carried item 4)**: `git fetch origin main` (d304d72..d45cd3f);
`git show origin/main:ci/validate.py` vs lane copy — single diff: main adds a
`windows.yml` `runs-on: windows-2025` exception in the workflow-line loop. The
tracked-`*.json` behavior (lines 14-15, `json.loads` of every tracked `*.json`) is
UNCHANGED → `.payload` fixture form remains required and valid. Main NOT merged into lane.

**Red-first evidence (T011)** — mutation pass, isolated scratch copies
(`/tmp/bsk-pg-impl/pg-wp02-redfirst.py` → `/tmp/bsk-pg-impl/pg-wp02-mut/`), each
plant = the defect the test must catch; bound to lane HEAD above. 17/17 RED,
unmutated control GREEN:

| plant (defect) | focused test | verdict |
|---|---|---|
| report-task missing not refused | BindingRefusals.test_missing_report_task | RED |
| componentKey comparison skipped | BindingRefusals.test_component_key_mismatch | RED |
| missing analysisId tolerated | BindingRefusals.test_incomplete_ce_task | RED |
| freshness window disabled | BindingRefusals.test_stale_report | RED |
| always-present loop skipped | ConditionRefusals.test_always_present_condition_missing_fails_even_below_boundary | RED |
| omission-at-boundary not refused | ConditionRefusals.test_omission_at_boundary_fails | RED |
| omission always refused (no tolerance) | ConditionRefusals.test_omission_below_boundary_tolerated_and_recorded | RED |
| None count coerced to 0 | ConditionRefusals.test_omission_without_count_fails_closed | RED |
| original check shape (new_violations only) | ConditionRefusals.test_rating_regression_fails_despite_zero_violations | RED |
| legacy violations reason dropped | ConditionRefusals.test_nonzero_new_violations_keeps_legacy_reason | RED |
| open-issue check skipped | DebtRefusals.test_new_open_issues_present | RED |
| accepted-debt check skipped | DebtRefusals.test_accepted_debt_present | RED |
| passing path forced to fail | CliWiring.test_pr_passing_path_logs_identifiers_only | RED |
| token echoed into log | CliWiring.test_pr_passing_path_logs_identifiers_only | RED |
| PR context demanded on push | CliWiring.test_push_mode_passes_without_pr_context | RED |
| fudge range reason dropped | CliWiring.test_unavailable_push_range_fails_closed | RED |
| push-range binding reason dropped | BindingRefusals.test_push_range_unavailable_fails_closed | RED |
| (control) unmutated full suite | test_sonar | GREEN |

Refusal-path → recorded exit reason (US1/FR-005): missing report-task.txt →
`binding: report-task.txt missing`; foreign project → `binding: report-task.txt
dashboard names …` / `binding: ce/task componentKey … does not match the expected
project`; incomplete ce/task → `binding: ce/task has no analysisId` (+ status/
componentKey/timestamp variants); stale → `binding: analysis is stale (N s old,
window 1800 s)`; omitted always-present → `condition: always-present condition …
is missing`; omitted fudged ≥20 → `condition: … omitted at N new lines (fudge
boundary 20)`; <20 → tolerated, logged as `note:`; no count → `condition: …
omitted and the new-lines count is unavailable` + `fudge: commit range
unavailable`; rating regression → `condition: … status ERROR is not OK` (+ overall
status reason) with legacy violations reason NOT fired; nonzero violations →
`Missing or nonzero new issues. Require Number of issues on new code = 0.`; open
issues → `debt: N new open issues of any severity on new code`; accepted debt →
`debt: N accepted issues on new code (accepted debt is never a gate condition)`;
push range unavailable → `binding: push commit range unavailable` + `fudge:
commit range unavailable`; checkout mismatch → `binding: checkout identity does
not match the PR head SHA` / `… push head SHA`. Passing path (US1 AS5):
`CliWiring.test_pr_passing_path_logs_identifiers_only` → exit 0, identifier-only
stdout (per-line regex + token-canary + `Bearer` assertions).

**Regression coverage**: `ci/sonar.py` had NO tests at the base commit (original
was module-level I/O code; nothing to migrate). The preserved behavior — push-to-main
runs without PR-context demand and enforces overall gate status + zero new
violations — is covered by `test_push_mode_passes_without_pr_context` and the
push/pull CLI wiring tests; the mutation pass above demonstrates each new test
fails on its intended assertion when the corresponding guard is removed.

**Interpretations / rulings applied**:
- CE binding keys `ce/task` by the same-job report-task.txt `ceTaskId` only
  (P6: `project_analyses` keys 404; never resolve ce/task from analysis keys).
- PR-event binding code path kept (PR context required, `pull_request.head.sha` ==
  `GITHUB_SHA`, PR number for issue queries); PR-analysis recording remains
  UNVERIFIED → hosted proof is WP05 T019 (per task ruling).
- Non-PR mode binds componentKey + SUCCESS + freshness + condition set; NO PR
  context demand; fudge counter = `git diff --numstat` added lines over
  `event.before..event.after` (PR mode: `base..head`); unavailable range → fail
  closed with recorded reason. Fudge boundary counts DIFF new lines for BOTH
  coverage and duplication (conservative proxy, carried item 7) — never Sonar's
  new-lines-to-cover counter.
- Accepted debt: `api/issues/search` `issueStatuses=ACCEPTED` + `sinceLeakPeriod=true`,
  total must be 0; never a gate condition (P4). New issues of ALL severities:
  `issueStatuses=OPEN` + `sinceLeakPeriod=true` (PR mode adds `pullRequest`).
- Freshness: ce/task `analysedAt` (fallback `submittedAt`) within 1800 s, ≤60 s
  future skew; clock injectable (`main(now=…)`) for deterministic tests.
- Expected project key read from `sonar-project.properties` (fail closed if absent);
  report-task `serverUrl` must be `https://sonarcloud.io`.
- Fixture forms pinned against anonymous live reads (2026-12-28): conditions carry
  `status/metricKey/comparator/periodIndex/errorThreshold/actualValue`; issues
  payload carries both top-level `total` and `paging.total`.

**Blocking**: none. Scratch: `/tmp/bsk-pg-impl/pg-wp02-{redfirst.py,validate-main.py,live-gate.json,live-issues-open.json,mut/}`.

### 2026-12-28 — WP02 rejection round 2: merge-ref checkout identity (feedback pg-wp02-reject-feedback.md)

**Defect (hosted, run 52400562506, PR #77)**: ci.yml's checkout has no `ref:`
override, so pull_request events check out the merge ref — GITHUB_SHA is the
merge commit, never `pull_request.head.sha`. The PR-mode equality comparison
failed closed on every run (`binding: checkout identity does not match the PR
head SHA`), for the wrong reason; the T024 clean control could never pass.

**Fix (ci/sonar.py)**:
- PR mode: head SHA must be present AND an ancestor of the checked-out revision
  (`git merge-base --is-ancestor head checkout`, fetch-depth: 0 history) —
  `head_is_ancestor()`; git cannot answer (None) → fail closed
  `binding: PR head ancestry could not be verified`; not an ancestor →
  `binding: PR head SHA is not an ancestor of the checked-out revision`.
  Head == checkout equality dropped (unsatisfiable on merge refs).
- Both modes: workspace HEAD (`git rev-parse HEAD`, `workspace_head()`) must
  equal GITHUB_SHA — stale-workspace check; unavailable → `binding: workspace
  HEAD unavailable`; mismatch → `binding: workspace HEAD does not match
  GITHUB_SHA`. Push mode's `after == GITHUB_SHA` comparison unchanged; HEAD
  equality is now actually checked (was GITHUB_SHA-vs-after only).
- All other binding fields untouched (report-task ceTaskId/dashboard/serverUrl/
  projectKey, ce/task SUCCESS/componentKey/analysisId/timestamps/freshness, PR
  number, push range). `event-pr.payload` fixture head SHA changed to
  `7777…` (≠ merge SHA) to model the merge-ref reality.

**Tests (ci/test_sonar.py)**: 36 tests (was 29). New: merge-ref acceptance
(`test_pr_merge_ref_head_ancestor_passes`), head-not-ancestor, ancestry
unverifiable, stale workspace (push + PR + CLI wiring), workspace HEAD
unavailable; `run_cli` mocks `workspace_head`/`head_is_ancestor` (real git
predicates proven by the hosted re-run of PR #77, not in offline tests); AS5
passing path green on the merge-ref form.

**Red-first (round 2 plants, same driver)**: 24/24 RED incl. 7 new plants
(merge-ref equality regression, ancestry-unverifiable skipped, ancestor-false
skipped, workspace-mismatch skipped, workspace-unavailable skipped, CLI
workspace predicate ignored, CLI ancestor predicate forced), unmutated control
GREEN. Bound to lane HEAD `c508f1d0dcaa75df341cff5d71766e21625e7340`
(changes uncommitted for orchestrator; WP02 base commit `fd15d0a`).

**Gates**: unittest discover → 36 OK; check-tools → no findings, rc=0;
validate.py → rc=0. Files: `ci/sonar.py`, `ci/test_sonar.py`,
`ci/fixtures/event-pr.payload` (all owned; nothing out-of-map). Pre-existing
`kitty-specs/.../decisions/index.json` deletion in the worktree is coordination
state, untouched. Control commit `eb2ebca` (synthetic S1135 in Session.java)
not touched — stays on the mission branch until the re-run proves the S1135
refusal.

**Blocking**: none.

### 2026-12-29 — WP02 rejection round 3: DM-6 fudge-counter erratum (feedback pg-wp02-reject-feedback-r3.md)

**Defect (hosted, run 52404377039, after the round-2 binding fix)**: the check
refused with `condition: new_coverage omitted at 3972 new lines (fudge boundary
20)` — a legitimate omission: the diff's 3972 lines were specs/docs/Python/
fixtures; the Java diff was +2 comment lines, so Sonar omits new_coverage by
design. The literal all-file counter contradicted the clean-control AC.
Operator DM-6 (01MAZG9YFSX1PJC1484X6V2Q5B): count only new Java-source lines in
the analyzed source sets. Spec erratum committed (793aae9: spec.md FR-3 + edge
cases; tasks.md Rulings).

**Fix (ci/sonar.py)**: `count_new_lines` now restricts the numstat count to
`.java` files under the analyzed source roots — `analyzed_source_roots()` reads
`sonar.sources` + `sonar.tests` from sonar-project.properties (the same file the
expected project key comes from); roots unavailable → fail closed
`fudge: analyzed source sets unavailable`. `numstat_path()` resolves rename
forms to the new path. Non-Java paths (docs, kitty-specs, *.py, fixtures, build
files) no longer count; behavior at/above 20 counted Java lines unchanged
(fail closed); below → legitimate omission + recorded note (existing path).
Both PR and push modes share the counter (PR: base..head; push: before..after).

**Tests (ci/test_sonar.py)**: 40 tests (was 36). New `FudgeCounter` (real local
git in temp repos — offline, no network): mixed-diff case (testFixtures Java
counts, stray non-Java under a Java root excluded, 3000 docs lines excluded →
count 2, the 52404377039 shape), both boundary sides on Java lines (19/20),
source-sets-unavailable fail-closed. New CLI case
`test_omitted_metrics_below_java_boundary_pass` (omitted-metrics gate payload +
Java counter 2 → exit 0 + recorded note). Decision-level boundary tests unchanged
(19/20 on the counted-lines input). AS5 + all refusal paths green.

**Red-first (round 3 plants, same driver)**: 28/28 RED incl. 4 new
(counter-not-java-restricted, roots-unavailable-not-fail-closed, cli-count-
ignored, cli-omission-note-turned-reason), unmutated control GREEN. Bound to
lane HEAD `1a5b835ce341794b33b7073738e6e666528f80bb` (changes uncommitted for
orchestrator; round-2 base commit in history).

**Gates**: unittest discover → 40 OK; check-tools → no findings, rc=0;
validate.py → rc=0. Files: `ci/sonar.py`, `ci/test_sonar.py` (all owned; nothing
out-of-map). Session.java / control commit eb2ebca untouched — stays until the
re-run proves the S1135 refusal.

**Blocking**: none.
