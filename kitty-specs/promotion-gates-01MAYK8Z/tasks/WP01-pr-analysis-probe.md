---
work_package_id: WP01
title: PR-analysis recording probe (gating diagnostic)
dependencies: []
requirement_refs:
- FR-001
planning_base_branch: pulse/promotion-gates
merge_target_branch: pulse/promotion-gates
branch_strategy: Planning artifacts for this mission were generated on pulse/promotion-gates. During /spec-kitty.implement this WP may branch from a dependency-specific base, but completed changes must merge back into pulse/promotion-gates unless the human explicitly redirects the landing branch.
subtasks:
- T001
- T002
- T003
- T004
phase: Phase 1 - Probe
history:
- timestamp: '2026-12-28T18:33:31Z'
  agent: system
  action: Prompt generated via tasks phase
agent_profile: architect-alphonso
authoritative_surface: .github/workflows/
create_intent:
- .github/workflows/probe.yml
execution_mode: code_change
model: spark/Qwen4-35B-A3B:high
owned_files:
- .github/workflows/probe.yml
role: implementer
tags: []
tracker_refs: []
---

## ⚡ Do This First: Load Agent Profile

Load the `architect-alphonso` profile (via `/ad-hoc-profile-load` or `spec-kitty agent profile show
architect-alphonso`) and apply its clauses before reading anything else. Then read: the mission
contract below, `kitty-specs/promotion-gates-01MAYK8Z/plan.md` (IC-01), `spec.md` (FR-001),
`research.md` (P3–P5), and `.github/workflows/ci.yml` (the pinned-action and step-shape patterns to
mirror).

# Objective

Determine — with a hosted, secret-safe diagnostic — how SonarQube Cloud records analyses produced
from GitHub PR events versus push/branch events, and what the analysis-token can actually do
(transition permission). The result fixes the binding fields WP02's promotion check may rely on and
the acceptance mechanism for WP05's concealment control. This is the mission's first technical task
and gates WP02.

# Context

- `api/ce/task` has NO revision field (research P5): binding is by construction (fresh same-job
  report-task.txt + ce/task SUCCESS + componentKey match + PR event context + checkout identity +
  freshness window).
- Anonymous API surface is verified (P4); token-required endpoints: `ce/task`, `project_branches/list`,
  `qualityprofiles/search`.
- The org secret `SONAR_TOKEN` exists (name-verified only, P3). NEVER read, echo, or log its value
  (NFR-002); use the `add_unredirected_header` pattern from `ci/sonar_failure.py` if an HTTP client
  needs the raw header, or pass it via an env var that is never printed.
- Operator decisions (resolved, see tasks.md Decisions): spending cap confirmed (proceed); fork PR
  authorized; tools/ exempt. The probe is within the confirmed spending.

# Subtasks

T001 — Author `.github/workflows/probe.yml`: dispatch-only (`workflow_dispatch`), `runs-on:
ubuntu-24.04`, pinned `actions/checkout@3d3c42e…` (copy the EXACT 40-char SHA from ci.yml:18 — do
not retype from memory). The job reads `SONAR_TOKEN` from secrets and
runs a Python snippet that: (a) queries `api/project_analyses/search` (public) for the latest
analysis IDs, then `api/ce/task?taskId=<id>` per ID with the token header; (b) calls
`api/project_branches/list?project=<key>` with the token; (c) prints SAFE
IDENTIFIERS ONLY: componentKey, analysisId, status, branch name + type (LONG/SHORT), timestamps,
scannerContext fields that are non-secret (projectKey, branch, prKey/pullrequest fields if present),
and the HTTP status of each call. Never print token, auth headers, or raw payloads containing them.
Keep the workflow under ~60 lines; actionlint-clean (no unused inputs, quoted expressions where
actionlint demands).

T002 — Verify locally: `bash ci/check-tools.sh` (actionlint + oasdiff) must pass with probe.yml
present; `python3 ci/validate.py` clean. Then push the mission branch and dispatch the probe via
`gh workflow run probe.yml --ref pulse/promotion-gates` (a mission-branch push triggers no CI run —
ci.yml's push trigger is main-only and the mission PR opens at WP05 T019 — so dispatch against
whatever analyses the public project already has, per P4, and record the keying from the probe's own
run).

T003 — Capture the probe run log (`gh run view --log`), extract the safe fields, and determine:
(a) are PR analyses recorded as PR analyses (prKey/pullrequest context present) or as branch/main
analyses? (b) how are branch analyses keyed (project_branches entries)? (c) what does ce/task return
for a PR-event analysis? (d) token capability: attempt a harmless permission probe — call
`api/issues/search?issueStatuses=ACCEPTED` (read) and record the HTTP status; do NOT attempt a real
transition on a production issue (C-006). Record whether the token type appears to be analysis-only
based on response headers/behavior; if inconclusive, mark "transition permission: unverified —
maintainer UI step required for the concealment control" (M-17 fallback).

T004 — Record the result in `research.md` as **P6** (method, raw safe-field extract, conclusions on
PR-vs-branch keying and token capability). Remove `.github/workflows/probe.yml` in the same commit
(the probe is temporary; its removal keeps the folded history clean) — record in P6 that the file was
removed after capture. Re-run `ci/check-tools.sh` after removal.

# Branch Strategy

Planning branch and merge target: `pulse/promotion-gates`. Work in the lane worktree allocated for
this WP; do not commit on the planning branch directly. The orchestrator commits after scope and key
checks (ocelle ground rules).

# Definition of Done

- probe.yml authored, actionlint + validate.py clean, dispatched, log captured.
- P6 recorded in research.md with the four determinations above (or explicit "unverified" markers).
- probe.yml removed; checks re-pass; research.md change committed by the orchestrator.

# Risks

- Token hygiene: any token echo in a log is a mission-level incident (NFR-002) — print identifiers
  only; if a payload might contain the token, redact before recording.
- actionlint: ci.yml's checkout pin is the source of truth; a mistyped SHA fails validate.py.
- A probe.yml lint violation would red the mission PR's verify once it exists (WP05 T019);
  check-tools.sh lints every workflow — run it locally before pushing.

# Reviewer Guidance

Check: no secret material in any recorded artifact; P6 answers all four questions or marks them
unverified; probe.yml absent at DoD; research.md is the only doc touched.

# Activity Log

## 2026-12-28T20:24Z — WP01 implementer (architect-alphonso), T001–T004 complete

- **Files changed**: owned — `.github/workflows/probe.yml` (created T001; removed T004 after capture);
  allowed per OC_ALLOW — `kitty-specs/promotion-gates-01MAYK8Z/research.md` (P6 recording). No other
  file touched; lane worktree clean after removal.
- **Mechanism deviation (orchestrator)**: `workflow_dispatch` 404s on a non-default branch, so the
  probe ran via a TEMPORARY paths-scoped push trigger (`branches: [pulse/promotion-gates]`,
  `paths: [.github/workflows/probe.yml]`, commit `9cd007f`) instead of dispatch; run 52377999325
  succeeded. Trigger removed together with probe.yml at T004.
- **Gates + counts**: `bash ci/check-tools.sh` green with probe.yml present (actionlint 1.7.12 +
  oasdiff 1.46.0; "No findings detected" ×2) and green again after removal (4 workflows);
  `python3 ci/validate.py` green both times (probe.yml was untracked at the first run, so validate.py
  was baseline-only then; the pin/runner regexes pass once tracked — the checkout SHA was copied
  programmatically from `ci.yml:18` and diff-verified byte-identical). Pinned action count in
  probe.yml: 1 (checkout `3d3c42e5aac5ba805825da76410c181273ba90b1`).
- **Red-first evidence**: plant 1 (unused `workflow_dispatch` input) was NOT flagged by actionlint
  v1.7.12 (exit 0) — recorded; plant 2 (duplicate `inputs` key + unquoted `$GITHUB_SHA` in the run
  block) → `check-tools.sh` exit 1, actionlint finding `probe.yml:7 [syntax-check]` — the gate
  demonstrably lints probe.yml and fails for the planted reason; restored good file → green.
  Log: `/tmp/bsk-pg-impl/pg-wp01-red.log`, `pg-wp01-gates.log`, `pg-wp01-gates-postremoval.log`.
- **Regression coverage**: N/A — no existing assertion changed or removed; the only repo-surface
  artifact was the temporary probe.yml, now removed with checks re-passing.
- **Log hygiene**: captured run log (`/tmp/bsk-pg-impl/pg-wp01-probe-run.log`, 227 lines) secret-pattern
  grep clean — only GitHub's `SONAR_TOKEN: ***` mask and the echoed source line; no token value in any
  recorded artifact (NFR-002).
- **P6 determinations**: (a) PR-analysis recording **unverified** (no PR-context field obtainable; no
  PR event in the probed window); (b) branch keying **verified** via `project_branches/list`
  (LONG/SHORT entries, `isMain`, nested `status` metric dict, no `analysisId`; stale Sonar record for
  `chore/sonar-gate-control` observed); (c) `ce/task` keyed by analysis key → **404 ×5** — analysis key
  is not a `ce/task` id; CE-task binding must use same-job `report-task.txt` `ceTaskId`; (d) token reads
  issues/branches (200/200) — token type indeterminate → **transition permission: unverified —
  maintainer UI step required for the concealment control** (M-17 fallback; C-006 honored).
- **Interpretations**: `project_analyses/search` answers anonymous (HTTP 200), extending P4's
  anonymous surface; the `workflow_dispatch`-on-mission-branch 404 is a GitHub platform behavior, not
  a workflow defect.