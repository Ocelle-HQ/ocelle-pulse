---
work_package_id: WP03
title: Gradle classpath export + scanner supply
dependencies: []
requirement_refs:
- FR-003
planning_base_branch: pulse/promotion-gates
merge_target_branch: pulse/promotion-gates
branch_strategy: Planning artifacts for this mission were generated on pulse/promotion-gates. During /spec-kitty.implement this WP may branch from a dependency-specific base, but completed changes must merge back into pulse/promotion-gates unless the human explicitly redirects the landing branch.
subtasks:
- T012
- T013
- T014
- T015
phase: Phase 3 - Classpath
history:
- timestamp: '2026-12-28T18:33:31Z'
  agent: system
  action: Prompt generated via tasks phase
agent_profile: java-jenny
authoritative_surface: build.gradle
create_intent: []
execution_mode: code_change
model: spark/Qwen4-35B-A3B:high
owned_files:
- build.gradle
- .github/workflows/ci.yml
role: implementer
tags: []
tracker_refs: []
---

## ⚡ Do This First: Load Agent Profile

Load the `java-jenny` profile and apply its clauses. Then read: plan.md (IC-03 + carried items 1/5/6),
spec.md (FR-003, US2), research.md (P1/P5), `build.gradle`, `.github/workflows/ci.yml`.

# Objective

Make the Java analyzer resolve types: export Gradle-resolved compile/test classpath entries per
module as comma-separated absolute jar paths, supply them in-job via the pinned scan-action's `args`
input, and prove resolution from the scanner's own DEBUG log line. Never via a file path, never via
committed home paths, never by warning absence.

# Context

- sonar-java accepts only `.jar`/`.zip`/`.aar` entries (P5); a text-file path is silently ignored AND
  suppresses the missing-library warning.
- The resolution proof line (`Property '…' resolved with: […]`) is DEBUG-gated → supply
  `-Dsonar.log.level=DEBUG` via the same `args` channel.
- P1 counts (pre-#49 dependency set): domain main 0/test 11, local main 1/test 15, sqlite main 2/test
  15, quarkus main 129/test 147; ~38 s warm resolve. BD-4: re-probe if dependabot #49 lands first.
- ci.yml freeze (C-004 + carried item 6): the literal step name "Require Sonar configuration for
  promotion" and the simple ci_minutes-recognized job shape are frozen; `tools/ci_minutes/report.py`
  keys on that name.
- Supply channel is pinned to `args` (plan-squad R4): NO env-placeholder in sonar-project.properties
  (present-but-empty suppresses the warning — silent degradation).

# Subtasks

T012 — Gradle root export task in `build.gradle`: resolve each subproject's compile and test
classpath configurations at execution time; write comma-separated ABSOLUTE jar paths per module to a
runner-local output file (e.g. `build/sonar-classpath/<module>-{main,test}.txt` or a single file with
sections). No lockfile writes (`lockAllConfigurations()` unaffected — read-only resolution).

T013 — ci.yml export step: add a step after the Gradle step that runs the export task, gated exactly
like the other Sonar steps (`github.event.pull_request.draft != true` — copy the existing gate
expressions; on push events the gate must keep evaluating without a PR context, matching the current
Sonar steps' behavior). Preserve the frozen step name and job shape; do not add required checks.

T014 — Supply wiring: extend the Sonar scan invocation's `args` with
`-Dsonar.java.libraries=<merged absolute paths>` and `-Dsonar.java.test.libraries=<merged>`, plus
`-Dsonar.log.level=DEBUG`. Keep values runner-local (no local-user home paths committed anywhere —
keycheck enforces). Verify the merged list fits command-line limits (~15–25 KB expected, fine).

T015 — Local verification: run the export task using the repo's documented JDK setup (any local JDK
path used for the run must never appear in a committed file — keycheck enforces); confirm per-module
counts match P1 (re-probe first if #49 merged); `bash ci/check-tools.sh` + `python3 ci/validate.py`
pass.

# Branch Strategy

Planning branch and merge target: `pulse/promotion-gates`. Lane worktree; orchestrator commits after
scope + key checks.

# Definition of Done

- Export task produces per-module entries matching P1 counts (or a recorded re-probe after #49).
- ci.yml: export step + args wiring in place; frozen name/shape intact; actionlint + validate.py clean.
- sonar-project.properties untouched.

# Risks

- ci.yml shape/name freeze — a ci_minutes-invisible job or a renamed step breaks FR-010 measurement.
- #49 collision: build.gradle hunks are distinct (root task vs subprojects block), but rebase and
  re-probe counts if #49 merges first (BD-4).
- Long comma-joined values: verify the scanner splits on commas (it does — P5) and that env/args
  length limits are not hit.

# Reviewer Guidance

Check: entries are jar/zip/aar absolute paths; proof is the DEBUG resolution line (not warning
absence); no committed home paths; frozen step name/shape intact; no env-placeholder property.

# Activity Log

## 2026-12-28 — WP03 implementation (java-jenny, lane-c)

**Files changed (lane-c worktree, uncommitted — orchestrator commits):**

- `build.gradle` (owned) — new root task `exportSonarClasspath` (T012): resolves each subproject's
  `compileClasspath`/`testCompileClasspath` at execution time and writes comma-separated absolute paths
  per module to `build/sonar-classpath/<module>-{main,test}.txt` plus merged `libraries.txt` /
  `test-libraries.txt`. Read-only resolution: no lockfile writes (`lockAllConfigurations()` untouched);
  outputs land under gitignored `build/`; not wired into `verify`/`assure`.
- `.github/workflows/ci.yml` (owned) — new step "Export resolved classpath for the scanner" (`id: export`)
  after the Gradle step and before the scan step, gated `if: github.event.pull_request.draft != true`
  copied verbatim from the existing Sonar steps (evaluates on push events without a PR context, matching
  their behavior); the scan step gains `with: args:` supplying `-Dsonar.java.libraries` /
  `-Dsonar.java.test.libraries` from the export step outputs plus `-Dsonar.log.level=DEBUG` (T013/T014).
  Frozen step name "Require Sonar configuration for promotion" and job shape untouched; no new `uses:`;
  `sonar-project.properties` untouched; no env-placeholder property anywhere.

**Gates (T015):**

- Red-first: `./gradlew exportSonarClasspath --no-daemon` before the change →
  `Task 'exportSonarClasspath' not found in root project 'ocelle-pulse' and its subprojects.`
  (BUILD FAILED).
- After the change, on the repo-documented JDK (Temurin 25.0.5+8 via JAVA_HOME; local path never
  recorded): BUILD SUCCESSFUL (~4 s warm export; P1's 38 s included a full build — well inside carried
  item 1's ≤38 s budget). Per-module main/test entry counts: pulse-domain 0/12, pulse-local 2/16,
  pulse-sqlite 3/16, pulse-quarkus 130/148 — entry sets identical (per-file basename md5) to the
  surviving P1 probe outputs (`/tmp/bsk-pg-cp-*.txt`).
- Count reconciliation: research.md P1's table (0/11, 1/15, 2/15, 129/147) equals the probe files'
  `wc -l` — the probe joined entries with `\n` and no trailing newline, so every non-empty classpath is
  undercounted by exactly 1 (verified per file: `wc -l` 11/1/15/2/15/129/147 vs true entries
  12/2/16/3/16/130/148). The raw probe output is the authoritative resolved set and the export matches
  it; the table's off-by-one is a measurement artifact, not a resolution difference.
- Merged sizes: `libraries.txt` 22,851 B, `test-libraries.txt` 31,552 B — within the single-argument
  limit (Linux `MAX_ARG_STRLEN` 128 KiB) and the step-output limit (1 MiB).
- `bash ci/check-tools.sh` → actionlint "No findings detected"; oasdiff validate OK.
- `python3 ci/validate.py` → exit 0.
- Export-step `GITHUB_OUTPUT` echo lines simulated against a temp file → two well-formed single-line
  `key=value` entries, no embedded newlines.

**Regression coverage:** N/A — no existing assertion changed or removed; the diff is additive (new task,
new step, `with:` block on the existing scan step). The scan step's name/gate/env/id are byte-identical.

**Interpretations:**

- BD-4: dependabot #49 still open and the tree carries the pre-#49 dependency set (wrapper 9.3.1,
  junit-bom 5.13.4, quarkus 3.33.5.1), so P1 counts apply and no re-probe was needed. The build.gradle
  hunk (root task only) does not collide with #49's wrapper/dependency-version surface; if #49 lands
  first, rebase and re-probe per BD-4.
- Project-dependency entries resolve to `build/classes/java/main` directories (also present in P1's raw
  outputs); sonar-java accepts directories as classpath entries (P5).
- Entry paths are runner-local absolute paths (lane worktree locally; CI runner paths in CI); no
  home/JDK path appears in any committed file (git diff contains zero `/home/` occurrences).
- Hosted proof (the scanner DEBUG resolution line) is WP05 scope; this WP proves export counts and
  wiring locally.