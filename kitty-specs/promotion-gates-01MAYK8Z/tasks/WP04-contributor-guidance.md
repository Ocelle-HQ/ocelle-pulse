---
work_package_id: WP04
title: Contributor guidance (CHANGELOG + README)
dependencies:
- WP02
- WP03
requirement_refs:
- FR-008
- FR-011
planning_base_branch: pulse/promotion-gates
merge_target_branch: pulse/promotion-gates
branch_strategy: Planning artifacts for this mission were generated on pulse/promotion-gates. During /spec-kitty.implement this WP may branch from a dependency-specific base, but completed changes must merge back into pulse/promotion-gates unless the human explicitly redirects the landing branch.
subtasks:
- T016
- T017
- T018
phase: Phase 4 - Guidance
history:
- timestamp: '2026-12-28T18:33:31Z'
  agent: system
  action: Prompt generated via tasks phase
agent_profile: minutes-maker-mahad
authoritative_surface: CHANGELOG.md
create_intent: []
execution_mode: code_change
model: spark/Qwen4-35B-A3B:high
owned_files:
- CHANGELOG.md
- README.md
role: implementer
tags: []
tracker_refs: []
---

## ⚡ Do This First: Load Agent Profile

Load the `minutes-maker-mahad` profile and apply its clauses. Then read: plan.md (IC-05), spec.md
(FR-008/FR-011, SC-007), CHANGELOG.md (existing entry style), README.md (maintainer setup section).

# Objective

Describe the new promotion behavior for contributors (charter documentation policy): a CHANGELOG
Unreleased entry and README maintainer-setup gate wording, including the small-diff (fudge-factor)
handling.

# Context

- CHANGELOG style: bold impact lead + issue reference (match existing Unreleased entries exactly).
- Concurrent CHANGELOG edits in open PRs #76 and #73 — expect a routine rebase at landing.
- FR-008's documentation clause: small-diff handling must be documented (the <20-new-lines fudge
  boundary and what the check enforces).
- No secrets, no home paths, no personal emails (keycheck).

# Subtasks

T016 — CHANGELOG.md Unreleased entry: what changed (promotion check hardening + classpath supply),
impact (promotion fails closed without complete, fresh, trusted Sonar evidence), issue reference
(#16). Match the existing entry format byte-for-byte in structure.

T017 — README.md maintainer-setup section: document the promotion gate's requirements (trusted
analysis, binding, classpath supply) and the small-diff handling (conditions appear from 20 new lines
up; below the boundary the check still enforces the always-present set).

T018 — Verify: `python3 ci/validate.py` clean (docs are not JSON-parsed, but run it anyway); rebase
on current main if #76/#73 touched CHANGELOG (routine conflict resolution, keep both entries).

# Branch Strategy

Planning branch and merge target: `pulse/promotion-gates`. Lane worktree; orchestrator commits.

# Definition of Done

- CHANGELOG Unreleased entry present, style-matched, issue-referenced.
- README documents the gate + small-diff handling.
- validate.py clean.

# Risks

- CHANGELOG rebase conflicts with #76/#73 (routine; keep both entries, chronological order).
- Do not document behavior WP02/WP03 did not ship (describe only what is implemented).

# Reviewer Guidance

Check: entry style matches existing entries; docs describe shipped behavior only; no secrets/paths.
# Activity Log

## 2026-12-28 — WP04 implementer (docs-only change)

**Files changed (lane worktree, orchestrator commits):**

- `CHANGELOG.md` (owned) — new Unreleased entry at the top of the list: bold impact lead + `(#16)` issue reference, two sentences, link to `README.md#maintainer-setup`; describes fail-closed promotion check (missing/mismatched evidence), gate conditions with zero new issues, classpath supply for Java type resolution, and the small-diff boundary. Structure matches existing entries byte-for-byte (lead/bold/paren-ref/blank-line separated).
- `README.md` (owned) — maintainer-setup Sonar paragraph extended after "Missing promotion evidence fails the ready build.": promotion check fails closed, binds analysis to head revision, requires fresh trusted evidence + gate conditions + zero new issues, resolves Java types from the build-exported classpath; coverage and duplication conditions appear from 20 new lines up, below the boundary the always-present set is still enforced.

**Gates (T018):**

- `python3 ci/validate.py` → exit 0 (clean).
- Keycheck: 0 occurrences of `/home/` or email patterns in CHANGELOG.md/README.md.
- check-tools not run (no workflow change).

**Red-first evidence:** N/A — documentation-only change; no new check or fix (rule applies to checks/fixes).

**Regression coverage:** N/A — no existing assertion changed or removed.

**Rebase note (T018):** origin/main already merged #73 and #76 with their CHANGELOG entries (#67 desktop handoff, #70 Windows rehearsal — both present in `origin/main:CHANGELOG.md`); the new entry does not duplicate them. Lane CHANGELOG is based on pre-merge main; landing rebase will interleave the two merged entries chronologically (routine conflict, keep both) per the WP risk note.

**Interpretations:**

- Documented only shipped behavior: fail-closed binding/freshness/conditions/zero-new-issues from WP02 (`ci/sonar.py`, `ALWAYS_PRESENT_CONDITIONS` incl. `new_violations`, open-issue and accepted-debt checks) and classpath export from WP03 (`exportSonarClasspath`). WP05 hosted proof not referenced (not shipped).
- Entry wording kept at user/behavior level per charter documentation policy; no `ce/task` internals, no fudge-counter mechanics beyond the documented boundary.
- Issue reference #16 ("Verify promotion gates and zero new Sonar issues on a trusted revision") per issue-matrix.json.

**Blocking:** none.
