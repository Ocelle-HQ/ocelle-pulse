---
affected_files: []
cycle_number: 2
mission_slug: promotion-gates-01MAYK8Z
reproduction_command:
reviewed_at: '2026-12-28T22:41:37Z'
reviewer_agent: user
wp_id: WP02
---

# WP02 rejection feedback — PR-mode checkout identity binding can never pass

Hosted control run 52400562506 (PR #77, event pull_request/synchronize, head eb2ebca):
the check step failed with `binding: checkout identity does not match the PR head SHA`.

## Defect

ci.yml's checkout has no `ref:` override, so on pull_request events actions/checkout checks
out the MERGE ref (refs/pull/N/merge) and GITHUB_SHA is the merge commit SHA. ci/sonar.py
(PR mode) compares that checkout SHA against `event.pull_request.head.sha` — the two are
never equal on a merge-ref checkout, so PR-mode binding fails closed on every run, for the
wrong reason. The clean trusted control (T024) could never pass either.

## Required fix (ci/sonar.py PR-mode binding + tests)

Bind the workspace to the event revision correctly:
1. PR mode: require the event's `pull_request.head.sha` to be present AND an ancestor of the
   checked-out revision (fetch-depth: 0 history is available: `git merge-base --is-ancestor`),
   and the checked-out revision (GITHUB_SHA) to equal the workspace HEAD (`git rev-parse HEAD`)
   — the workspace-identity check catches a stale workspace; the ancestor check binds the
   revision to the PR head. Drop the head == checkout equality (unsatisfiable on merge refs).
2. Push mode: keep after == GITHUB_SHA == HEAD (push events check out the pushed SHA; the
   existing comparison is correct — verify HEAD equality is actually checked, not just
   GITHUB_SHA vs after).
3. Keep every other binding field unchanged (report-task ceTaskId, ce/task SUCCESS,
   componentKey, analysisId, timestamp/freshness, PR number).
4. Update ci/test_sonar.py: the PR-mode binding tests must cover the merge-ref case (head
   ancestor of checkout, not equal) + a stale-workspace case (HEAD != GITHUB_SHA) + the
   existing mismatch cases; keep the AS5 passing path green. Red-first for the new plants.
5. Re-run the full local suite + check-tools + validate.py; append the Activity Log.

Evidence: run log at /tmp/bsk-pg-impl/ (capture pending from orchestrator round); the refusal
line is verbatim from ci/sonar.py:200.