# Research: promotion-gates

## Probe P1 — Gradle classpath export (feasibility, design phase)

- **Ref**: `pulse/promotion-gates` @ `c18dfc9` (scaffold commit on top of main `d304d72`).
- **Tool versions**: Gradle wrapper 9.3.1, Temurin JDK 25.0.5+8 (machine JDK via JAVA_HOME), local Gradle user home `~/.gradle` (dependencies cached after first resolve).
- **Command**: init script registering a `bskDumpCp` task per java subproject that writes
  `configurations.compileClasspath.files` and `configurations.testCompileClasspath.files` to text files; run
  `./gradlew --no-daemon --init-script /tmp/bsk-pg-probe.gradle bskDumpCp` (scratch init script; repo untouched).
- **Observed result** (BUILD SUCCESSFUL, 38 s warm):

  | module | compileClasspath entries | testCompileClasspath entries |
  |---|---|---|
  | pulse-domain | 0 | 11 |
  | pulse-local | 1 | 15 |
  | pulse-sqlite | 2 | 15 |
  | pulse-quarkus | 129 | 147 |

  pulse-domain main has no dependencies (framework-free domain, as the charter requires).
  pulse-quarkus entries include the Quarkus 3.33.5.1 BOM-expanded jars from the Gradle cache.
- **Decision**: a Gradle task that writes resolved compile/test classpaths to repo-relative files is
  feasible and cheap; `sonar.java.libraries` / `sonar.java.test.libraries` can point at those files.
  This closes the scanner's reported missing-libraries warning and the unresolved imports/types.
- **Constraint noted**: classpath paths must be runner-local at analysis time; the files must be produced
  in the same CI job (or a trusted step) before the scan, and must not embed home-directory paths in
  committed state.

## Probe P2 — source-set inventory (design phase)

- Tracked Java files: 68 (matches the indexed count in the established main analysis).
  - main: pulse-domain 4, pulse-local 21, pulse-sqlite 4, pulse-quarkus 9 (= 38)
  - test: pulse-domain 1, pulse-local 15, pulse-sqlite 3, pulse-quarkus 9 (= 28)
  - testFixtures: pulse-local 2
- `sonar-project.properties` covers the four modules' main/test/testFixtures sources and binaries, and
  per-module JaCoCo XML reports. It does **not** declare `sonar.java.libraries` / `sonar.java.test.libraries`
  (the scanner warned twice) and does not include `tools/` (33 tracked Python files of contributing
  automation; the repo-wide .py count is 37 incl. ci/ and contracts/) or `examples/`, `contracts/`, `docs/`
  (non-Java, non-analyzed by the Java analyzer).
- Decision input for FR-004: the inventory gap is `tools/` Python plus any non-Java languages; whether to
  analyze them is an operator/maintainer decision (SonarQube Cloud Python analysis availability depends on the
  plan), not assumed here.

## Probe P3 — current gate evaluation (reading, design phase)

- `ci/sonar.py` at `d304d72`: reads `.scannerwork/report-task.txt` → `ce/task` → `analysisId` →
  `qualitygates/project_status`; requires overall `status == OK` and condition `new_violations`
  `status == OK` with `actualValue == '0'`. Nothing else: no project binding, no PR/branch binding,
  no revision binding, no explicit checks of coverage/duplication/hotspot/accepted-debt conditions,
  no staleness check. Confirms the handoff statement.
- `ci/sonar_failure.py`: post-failure diagnostics; metric names/numbers/rule ids only; PR inventory
  diagnostic-only. Token is sent with `add_unredirected_header` (no redirect leak) — keep that pattern.
- `sonar_failure.py` hardcodes project key `Ocelle-HQ_ocelle-pulse` for the diagnostic inventory only.
- Ruleset "Protect main" (active): PR required, 0 required approvals, stale-review dismissal on push,
  thread resolution required, extra approval for unattributed changes; required checks `verify`, `codeql`;
  non-fast-forward; deletion blocked; no bypass actors.
- Org secrets present (names only): `SONAR_TOKEN` (org-level), plus unrelated npm tokens.
  Repo variable `SONAR_ENABLED=true`. No repo-level secrets. No local `SONAR_TOKEN` value was read or needed.

## Probe P4 — live Sonar project settings (anonymous reads, 2026-12-28 ~16:20 UTC)

The project is public and most of the relevant API surface answers anonymous reads; no credential was used.

- `api/components/show?component=Ocelle-HQ_ocelle-pulse` → org `ocelle-hq`, visibility public,
  last analysis 2026-12-28T14:49:54+0000, leak period date 2026-12-28T03:08:21+0000, version "not provided".
- `api/qualitygates/project_status?projectKey=Ocelle-HQ_ocelle-pulse` → overall **OK** with exactly seven
  conditions, all OK:

  | metricKey | comparator | errorThreshold | actualValue |
  |---|---|---|---|
  | new_reliability_rating | GT | 1 | 1 |
  | new_security_rating | GT | 1 | 1 |
  | new_maintainability_rating | GT | 1 | 1 |
  | new_coverage | LT | 90 | 98.3 |
  | new_duplicated_lines_density | GT | 3 | 0.0 |
  | new_security_hotspots_reviewed | LT | 100 | 100.0 |
  | new_violations | GT | 0 | 0 |

  New-code period: `mode=previous_version`, `date=2026-12-28T03:08:21+0000` (index 1). Shape-drift note
  (R3 refutation, 2026-12-28): the top-level `newCodePeriod` field now reads null; period info lives at
  condition level (`periodIndex`) — enforcement must read conditions, not the top-level field. There is
  **no** accepted-debt condition in the live gate; "zero new accepted debt" must be enforced independently
  (`issues/search` with `issueStatuses=ACCEPTED` + `sinceLeakPeriod=true`, both re-verified by R3) by
  `ci/sonar.py`.
- `api/issues/search` and `api/hotspots/search` for the project: **0 issues, 0 hotspots** (clean baseline;
  no pre-existing accepted debt to conceal).
- `api/rules/search` requires `organization=ocelle-hq` (404/400 without it); `api/qualityprofiles/search`
  with `projectKey` requires organization membership → profile binding and per-rule activation for this
  project cannot be read anonymously; that stays a maintainer/token inspection item.
- Quality-gate fudge factor (docs.sonarsource.com, quality-gate pages): duplication conditions ignored
  until **new lines ≥ 20**; coverage conditions ignored until **new lines to cover ≥ 20**; enabled by
  default, per-project override, CI parameter `sonar.qualitygate.ignoreSmallChanges`. Omitted conditions
  are the "omitted metrics" case; the check's fail-closed rule must be new-lines-aware for exactly the
  `new_coverage` / `new_duplicated_lines_density` pair.
- Anonymous reads cover gate conditions, issues and hotspots; `ce/task`, `project_branches/list` and
  profile queries need the token (CI-side or maintainer).

## Probe P5 — R1 squad corrections to earlier probes (2026-12-28)

- The architect lens source-verified sonar-java classpath handling: `sonar.java.libraries` entries are
  accepted only as `.jar`/`.zip`/`.aar` files (or directories/globs); a text-file path is silently
  ignored **and suppresses** the missing-library warning. P1's "point at those files" is therefore wrong:
  the resolved entries must be supplied as comma-separated absolute paths generated in-job (scan-action
  args — pinned by plan-squad R4; the env-placeholder alternative drops out: a present-but-empty
  property suppresses the missing-library warning), and resolution proven from the scanner's own log
  (at `-Dsonar.log.level=DEBUG`, which sonar-java gates the line behind), not warning absence.
- `api/ce/task` carries `componentKey`, `analysisId`, `status`, timestamps and `scannerContext` — **no
  revision field**. Revision binding cannot come from the analysis record; binding is by construction
  (same job, fresh report-task.txt, SUCCESS + componentKey match) plus a live probe of how PR analyses
  are recorded (PR analysis vs main-branch analysis) before the binding check is written.
- PR #49 (open dependabot) bumps quarkus 3.33.5.1→4.0.2.1, junit-bom 5.13.4→6.1.3, wrapper 9.3.1→9.9.4
  and touches the same build files; P1's classpath counts are valid only for the pre-#49 dependency set.

## Probe P6 — PR-analysis recording + token capability (hosted probe, WP01, 2026-12-28)

- **Method**: temporary `.github/workflows/probe.yml` (61 lines, dispatch-intended; checkout SHA copied
  byte-identical from `ci.yml:18`, diff-verified) committed `fb56ef3`. `workflow_dispatch` 404s on a
  non-default branch, so the orchestrator added a TEMPORARY push trigger scoped to
  `branches: [pulse/promotion-gates]` + `paths: [.github/workflows/probe.yml]` (`9cd007f`) — recorded
  mechanism deviation; the trigger left with the file. Run 52377999325 (push of `9cd007f`) succeeded;
  the captured log passed a secret-pattern grep (only GitHub's `SONAR_TOKEN: ***` mask and the echoed
  source line — no secret value). `.github/workflows/probe.yml` was REMOVED after capture; checks
  re-passed (check-tools exit 0, validate.py exit 0).
- **Raw safe-field extract** (2026-12-28T20:21:37Z, project `Ocelle-HQ_ocelle-pulse`):
  - `project_analyses/search` anonymous → **HTTP 200** (extends the P4 anonymous surface; the token
    fallback never fired). Latest five analyses (key, date):
    `8c319bc3-d517-4407-8a96-9f87e8460c0f` 2026-12-28T19:46:53+0000;
    `fc1afb69-dc9f-4fbd-9a42-22559a74d8a9` 19:44:26+0000;
    `b26bd9d0-d9ea-4745-b84e-75a3c47c9abf` 17:30:28+0000;
    `57cc8080-375b-496c-b0f8-1e09d9fe6ae9` 16:34:23+0000;
    `e057b6ac-6270-49b7-9f98-cd2ec6a7a100` 14:49:54+0000 (= the P4 "last analysis").
  - `ce/task?id=<analysis key>` for all five keys → **HTTP 404**, empty task (no scannerContext, no
    status, no analysisId).
  - `project_branches/list?project=Ocelle-HQ_ocelle-pulse` with token → **HTTP 200**; entries:
    `main` LONG isMain=True status `{qualityGateStatus: OK, bugs: 0, vulnerabilities: 0, codeSmells: 0}`;
    `chore/sonar-gate-control` SHORT isMain=False status `{qualityGateStatus: ERROR, bugs: 0,
    vulnerabilities: 1, codeSmells: 0}`; no `analysisId` field on entries.
  - `issues/search?componentKeys=Ocelle-HQ_ocelle-pulse&issueStatuses=ACCEPTED` with token →
    **HTTP 200**, total 0.
- **(a) PR-analysis recording**: **unverified.** No PR-context field was obtainable: `ce/task` keyed by
  the analysis key 404s (no scannerContext), `project_branches/list` shows no PR-keyed entries, and the
  five window analyses' events are not visible from the probed surface (no mission PR exists yet; the
  WP05 T019 PR is the first PR event to test). Binding must keep relying on same-job construction (P5).
- **(b) Branch-analysis keying**: **verified.** Branch analyses surface as LONG (main) / SHORT (branch
  name) `project_branches/list` entries with `isMain`, a nested `status` metric dict
  (qualityGateStatus/bugs/vulnerabilities/codeSmells) and no `analysisId`. Observation: the Sonar-side
  record for `chore/sonar-gate-control` still exists (gate ERROR, 1 vulnerability) although that branch
  is gone from origin (BD-7 context) — stale Sonar branch records outlive the git branch.
- **(c) `ce/task` for a PR-event analysis**: not obtainable. The probe keyed `ce/task` by the
  `project_analyses/search` analysis key and every call 404'd: the analysis key is NOT a valid
  `ce/task` id; `ce/task` must be keyed by the same-job `report-task.txt` `ceTaskId` (the P3/`sonar.py`
  pattern). No PR-event analysis payload was captured.
- **(d) Token capability**: read probe `issues/search` (ACCEPTED) → 200/total 0, and
  `project_branches/list` → 200: the token reads issues and branches. Response headers were not
  captured, and P4 already showed anonymous reads answer `issues/search` on this public project, so the
  behavior does not discriminate the token type. **Transition permission: unverified — maintainer UI
  step required for the concealment control** (M-17 fallback; C-006 honored: no transition attempted).
- **Consequences for WP02**: binding stays report-task.txt `ceTaskId` → `ce/task` SUCCESS +
  componentKey match + freshness window (never resolve `ce/task` from `project_analyses` keys — 404);
  non-PR mode can key on `project_branches/list` (name/type/isMain/status.qualityGateStatus); PR-event
  analysis recording stays unverified until a real PR analysis exists (WP05).