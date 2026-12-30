# Implementation Plan: Verify promotion gates and zero new SonarQube Cloud issues

**Branch**: `pulse/promotion-gates` | **Date**: 2026-12-28 | **Spec**: [spec.md](spec.md)
**Input**: Ocelle-HQ/ocelle-pulse#16 + operator handoff (see spec.md Input)

## Summary

The promotion check (`ci/sonar.py`) currently trusts the scanner's task chain and checks only overall
gate status plus `new_violations`. The plan: (1) probe how SonarQube Cloud records PR analyses (the one
risky assumption), (2) harden the check into a fail-closed, binding-by-construction gate evaluator with
offline fixtures, (3) supply the Java analyzer with Gradle-resolved classpath entries, (4) run the
negative and clean hosted controls with redacted evidence, (5) update contributor guidance. No ruleset,
org-default or live-gate changes; the prior gate stays in force throughout (C-003).

## Carried from the post-spec squad (explicit)

1. **Timeout headroom (M-18 deferred)**: the `verify` job carries `timeout-minutes: 12`; the
   classpath-export step adds ~38 s warm (P1) plus extra Web API calls in the check (unmetered, seconds).
  Decision: keep the 12-minute timeout; the export step adds ≤ ~38 s warm plus seconds of API time on
  non-draft runs (draft runs skip it entirely). Re-measure with `tools/ci_minutes` on the control runs
  (FR-010) and report any gap explicitly.
2. **PR-analysis-type probe (FR-001 prerequisite)**: `ce/task` has no revision field and it is unverified
   whether PR analyses are recorded as PR analyses or land as main-branch analyses. First technical task
   (IC-01); result recorded in research.md P6 before the binding check is written.
3. **Non-Java scope decision (FR-004)**: `tools/` (33 tracked .py) and other non-Java directories —
   analyze vs formal exemption is an owner decision via Decision Moment at implementation; closure gates
   AC(1). SonarQube Cloud Python availability depends on the plan; C-002 forbids a paid tier.
4. **Minor-finding rule (US3)**: candidate `java:S1135` (TODO tags, MINOR, harmless, deterministic);
   activation in the project profile must be confirmed (token/maintainer) before the hosted control. If
   no suitable active rule exists, a project-specific profile requires owner approval (C-008).
5. **BD-4 landing rule**: dependabot #49 bumps quarkus/junit-bom/wrapper on the same build files; P1
   classpath counts are valid only for the pre-#49 dependency set. Re-probe before landing on #49's tree.
6. **C-004 shape constraint**: keep the literal step name "Require Sonar configuration for promotion"
   and the simple ci_minutes-recognized job shape in any `ci.yml` edit.
7. **Counter distinction (R5 observation)**: the fail-closed omission rule keys on ≥20 new lines in the
   PR diff for both coverage and duplication (conservative proxy); implementers must not conflate the
   new-lines counter with Sonar's new-lines-to-cover counter when writing the "both sides" fixtures.
8. **Operator spending limit**: hosted actions (probe + controls) run only after the operator confirms
   the CI spending limit (NFR-006) — asked as a multiple-choice at implementation start; the charter
   targets (5/10 draft, 12/30 ready) are compared separately (FR-010).

## Technical Context

**Language/Version**: Java 25 (build), Python 3 (ci/ and tools/ scripts, stdlib only), Gradle wrapper 9.3.1
**Primary Dependencies**: none new. SonarQube Cloud Web API (urllib), Gradle built-in configuration API.
The pinned `SonarSource/sonarqube-scan-action@df8fcbf` stays as-is; its documented `args` input is the
supply channel for the classpath properties.
**Storage**: N/A (Web API reads only; offline fixtures are files)
**Testing**: offline regression fixtures for the check logic (`ci/test_sonar.py`, co-located-test
convention per `tools/ci_minutes/test_report.py`), fixture payloads in non-`.json` form (`.payload`)
because `ci/validate.py` JSON-parses every tracked `*.json`; red-first evidence for every refusal path;
hosted controls on disposable synthetic changes.
**Target Platform**: GitHub Actions `ubuntu-24.04` runners (validate.py-enforced, C-004), SonarQube Cloud public project
**Project Type**: single Gradle multi-module repo (pulse-domain, pulse-local, pulse-sqlite, pulse-quarkus)
**Performance Goals**: charter CI targets — draft ≤5 min elapsed / 10 runner-minutes; ready ≤12 / 30;
measured via `tools/ci_minutes`, not assumed
**Constraints**: no org-default/ruleset/live-gate changes (C-001); no secrets in evidence (NFR-002);
fail-closed (NFR-001); public build preserved (NFR-005); metadata-only collection untouched (NFR-007)
**Scale/Scope**: `ci/sonar.py` (+fixtures), `build.gradle` root task, `ci.yml` steps, CHANGELOG/README;
68 tracked Java files indexed by the analysis

## Charter Check

Gate-by-gate against `.kittify/charter/charter.md`:

- Quality gates (zero new issues of any severity; hotspots reviewed; ≥90% new coverage; ≤3% duplication;
  no blanket suppression/silent acceptance/gate weakening) — enforced by the hardened check (IC-02);
  the live gate already defines all seven conditions (research.md P4). **Pass by design.**
- Review policy (focused review before merge; CI cost review) — Ocelle review process + FR-010. **Pass.**
- Performance targets (measure both elapsed and runner minutes; cancel superseded runs) — `concurrency
  cancel-in-progress` already in ci.yml; FR-010 measures. **Pass.**
- Deployment constraints (public build from public inputs; EUPL-1.2) — no new dependencies; SPDX header
  rule unchanged. **Pass.**
- Documentation policy (update contributor guidance with behavior changes) — FR-011/SC-007. **Pass.**
- Risk boundaries (never pass secrets to untrusted builds; metadata-only collection) — NFR-003/NFR-007;
  fork runs receive no secrets by construction. **Pass.**
- Exception policy (no waiving genuine new issues to merge) — C-005/C-006; controls are synthetic. **Pass.**

No violations; Complexity Tracking empty.

## Project Structure

### Documentation (this mission)

```
kitty-specs/promotion-gates-01MAYK8Z/
├── plan.md              # this file
├── research.md          # probes P1-P5 (+P6 probe result)
├── spec.md              # R6-PASS spec (f7a2201)
├── reviews/spec.squad.md
└── tasks.md             # tasks phase output
```

### Source Code (repository root)

```
ci/
├── sonar.py             # hardened promotion check (IC-02)
├── sonar_failure.py     # unchanged diagnostics
├── validate.py          # unchanged (constrains fixture form)
└── test_sonar.py        # NEW offline regression fixtures (IC-02)
.github/workflows/
├── ci.yml               # export step + draft gating (IC-03); step names/shape frozen
└── (probe.yml)          # NEW temporary dispatch-only diagnostic (IC-01), removed after P6
build.gradle             # NEW root task exporting resolved classpath entries (IC-03)
sonar-project.properties # unchanged unless the FR-004 decision chooses analysis of non-Java (IC-06)
CHANGELOG.md             # Unreleased entry (IC-05)
README.md                # maintainer-setup gate wording (IC-05)
```

**Structure Decision**: changes stay in the existing `ci/`, workflow and root-build surfaces; tests
co-locate per the `tools/*/test_*.py` convention. No new modules, no new directories of code.

## Pins and supply chain

- No new dependencies of any kind (Gradle built-ins, Python stdlib, existing pinned actions).
- Existing pins unchanged: `actions/checkout@3d3c42e…`, `SonarSource/sonarqube-scan-action@df8fcbf…`.
  Any new workflow (the temporary probe) pins `actions/checkout` by the same 40-char SHA
  (`ci/validate.py` enforces), runner `ubuntu-24.04`, dispatch-only, and must pass `actionlint`
  (`check-tools.sh` lints every workflow on every run — a probe.yml violation reds the mission PR itself).
- Gradle dependency verification + lockfiles untouched; if #49 merges first, BD-4 re-probe applies.

## Implementation Concern Map

> Concerns are not WPs; the tasks phase translates them. Disjoint owned-file surfaces make lanes viable.

### IC-01 — PR-analysis recording probe (gating)

- **Purpose**: determine how SonarQube Cloud records analyses from GitHub PR events (PR analysis with
  metadata vs main-branch analysis) and what binding fields `ce/task`/`project_branches/list` actually
  return, before the binding check is written.
- **Relevant requirements**: FR-001 (binding), SC-001, NFR-007 (probe reads metadata only).
- **Affected surfaces**: temporary `.github/workflows/probe.yml` (dispatch-only, reads SONAR_TOKEN,
  logs safe identifiers only: componentKey, analysis status, branch names/types, timestamps — never the
  token or raw payloads with sensitive fields); result recorded in research.md P6; workflow removed
  after the probe (or kept out of the folded history if removed pre-merge).
- **Sequencing/depends-on**: none first; IC-02 depends on it. Hosted run → operator spending-limit
  confirmation required before dispatch (NFR-006).
- **Risks**: token hygiene (never echo the token; `add_unredirected_header` pattern per sonar_failure.py);
  log hygiene (safe identifiers only); the probe must not change gate semantics.

### IC-02 — Promotion check hardening + offline fixtures

- **Purpose**: turn `ci/sonar.py` into a fail-closed evaluator: binding-by-construction (fresh
  same-job report-task.txt, `ce/task` SUCCESS + componentKey match, PR event context, checkout
  identity, freshness window), always-present condition set (3 ratings + hotspots-reviewed +
  new_violations) with fudge-aware omission rule for coverage/duplication (new-lines-aware via the PR
  diff), independent accepted-debt check (`issues/search` `issueStatuses=ACCEPTED` + `sinceLeakPeriod=true`
  on new code = 0), safe-identifier logging only. Two modes: PR-event mode (binding includes PR event
  context) and non-PR mode (push/branch analyses bind by componentKey + SUCCESS + freshness + condition
  set, no PR-context demand — preserves current push-to-main behavior); the P6 probe captures how branch
  analyses are keyed alongside PR analyses. Non-PR mode counter: the push event's commit range
  (event.before..event.after) substitutes for the PR diff in the fudge-aware omission rule; if the
  range is unavailable, fail closed with a recorded reason. Import-safe refactor of `ci/sonar.py` (main guard / function
  split) so `ci/test_sonar.py` can import decision logic offline; suite runs via
  `python3 -B -m unittest discover -s ci`.
- **Relevant requirements**: FR-001, FR-002, FR-005, FR-008, NFR-001, NFR-004, NFR-007, SC-004.
- **Affected surfaces**: `ci/sonar.py`, `ci/test_sonar.py` (new). Fixtures as `.payload` files (or
  generated untracked), never tracked `*.json` (validate.py).
- **Sequencing/depends-on**: IC-01 (probe result fixes the binding fields).
- **Risks**: API shape drift (top-level `newCodePeriod` already null — read conditions, P4); the
  coverage-vs-duplication counter distinction (carried item 7); offline tests must not touch the network.

### IC-03 — Classpath export and scanner supply

- **Purpose**: Gradle-resolved compile/test classpath entries reach the analyzer as comma-separated
  absolute jar paths (`sonar.java.libraries` / `sonar.java.test.libraries`), generated in-job after the
  Gradle step, draft-gated like the other Sonar steps, proven by the scanner's resolution log line —
  never by warning absence, never as a file path, never as committed home paths. Control runs supply
  `-Dsonar.log.level=DEBUG` via the same `args` channel so the resolution line exists (sonar-java emits
  it only at DEBUG; the DEBUG stream also emits "was ignored from java classpath" entry-validation lines
  — runner-local paths only, safe under NFR-002).
- **Relevant requirements**: FR-003, US2 AS1-AS2, SC-003, NFR-005; carried items 5 (BD-4) and 1 (timeout).
- **Affected surfaces**: `build.gradle` (root export task), `.github/workflows/ci.yml` (export step +
  args wiring), `.gitignore` if export files land in-tree.
- **Sequencing/depends-on**: independent of IC-02 (different files); coordination with #49 per BD-4.
- **Risks**: ci.yml shape/name freeze (C-004, carried item 6); cache-read-only PRs still resolve from
  the cache (setup-gradle `cache-read-only` at ci.yml:28 permits reads; P1 = local warm resolve —
  CI-mode timing covered by the FR-010 re-measurement); long comma-joined values fit command-line
  limits (~15 KB for quarkus-main).

### IC-04 — Hosted controls and evidence record

- **Purpose**: run the negative controls (single minor issue; accepted-finding concealment; missing /
  stale / mismatched evidence; fork promotion) red-first, then the clean trusted control on the final
  revision, recording commands, fixture versions, sanitized run links, SHA, analysis ID and gate
  conditions bound to the tested commit; measure elapsed/runner minutes via `tools/ci_minutes`.
- **Relevant requirements**: FR-006, FR-007, FR-009, FR-010, NFR-002, NFR-003, NFR-006, SC-001, SC-002,
  SC-005, SC-006 (evidence half: exact required checks + actual branch protection in the PR body).
- **Affected surfaces**: no permanent repo surface — disposable synthetic commits on the mission branch
  (controls) and the PR-body evidence table; `tools/ci_minutes` read-only.
- **Sequencing/depends-on**: after IC-02/IC-03 land on the branch; operator spending-limit confirmation
  first (confirmed 2026-12-28: cap in effect, proceed); fork PR authorized (2026-12-28: fork under the
  maintainer account, draft PR, closed after evidence); minor-finding rule activation confirmed
  (carried item 4); ordering fail-first → pass → regression (US3 Independent Test / SC-002 ordering).
- **Risks**: controls must not touch production issues or accept genuine findings (C-006/BD-8); the
  synthetic minor-issue commit never merges and must be hygiene-clean (SPDX header, comment-only TODO
  form, no coverage impact) so the recorded refusal comes from the promotion check, not an upstream
  gauge (validate.py/jacoco run before the Sonar steps); the end-to-end fork control requires a genuine
  fork PR (public repo per P4; fork under the maintainer account; PR from the fork → FORK=true → the
  Require step exits 1 before the scan and GitHub's pull_request secret policy withholds secrets) — an
  offline synthetic-event test is a logic test that does not by itself satisfy FR-006; the concealment
  control's issue transition needs "Administer Issues" permission (an analysis token typically lacks
  it) — fold a token-type + transition-permission check into the carried-item-4 inspection and record
  who/what performs the acceptance.

### IC-05 — Contributor guidance

- **Purpose**: CHANGELOG Unreleased entry + README maintainer-setup gate wording describe the new
  promotion behavior (charter documentation policy).
- **Relevant requirements**: FR-008 (documentation clause), FR-011, SC-007.
- **Affected surfaces**: `CHANGELOG.md`, `README.md`.
- **Sequencing/depends-on**: last (describes the shipped behavior).
- **Risks**: changelog entry style (bold impact lead + issue ref) must match existing entries;
  concurrent CHANGELOG edits in open PRs #76 and #73 — expect a routine rebase at landing.

### IC-06 — Non-Java scope decision

- **Purpose**: own both halves of FR-004: (a) derive the source-set inventory at the final revision and
  compare it with the scanner logs (recorded in IC-04's evidence), and (b) close the non-Java gap via
  Decision Moment; if analysis is chosen and available without a paid tier, extend the scanner source
  config; the decision's record gates AC(1) closure either way. Decision Moment framing must include
  the coverage consequence: analyzing Python without a coverage pipeline likely self-blocks the ≥90%
  new_coverage gate on Python-touching PRs (report-less Python counts as uncovered — source-confirmed),
  so analyze ⇒ instrument Python coverage or the gate self-blocks; exemption ⇒ recorded, no coverage
  impact.
- **Relevant requirements**: FR-004, AC(1).
- **Affected surfaces**: possibly `sonar-project.properties`; the Decision Moment record.
- **Sequencing/depends-on**: independent; asked at implementation start alongside the spending limit.
  Decision recorded 2026-12-28 (operator, multiple choice): formal exemption — no analysis of
  tools/, no coverage impact; the decision record closes AC(1) alongside the inventory comparison.
- **Risks**: an exemption must be recorded, not silent (FR-004: an exemption cannot silently satisfy
  "all contributing source sets are analyzed"); SonarQube Cloud plan capability unknown until the
  maintainer/token inspection (carried item 3).