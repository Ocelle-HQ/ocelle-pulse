# Mission Specification: Verify promotion gates and zero new Sonar issues

**Mission Branch**: `pulse/promotion-gates`
**Created**: 2026-12-28
**Status**: Ready — post-spec squad R6 PASS (f7a2201)
**Input**: Ocelle-HQ/ocelle-pulse#16 (excerpt below), operator handoff "Pulse #16 · Local maintainer handoff", charter at `.kittify/charter/charter.md`.

> **Issue #16 (excerpt).** "The draft workflow can pass without Sonar evidence. At 54b34ce promotion checks
> require configuration. GitHub Actions settings and Sonar organisation access have not been verified. A green
> draft alone cannot establish release quality. … Confirm the project and baseline, configure the gate, and
> demonstrate required checks on the latest ready commit. Verify zero new issues of all severities independently
> of ratings, no new accepted debt, all new hotspots reviewed, at least 90 percent new coverage and at most 3
> percent new duplication. Document small-diff handling. Keep untrusted contributions credential-free."
>
> **Acceptance criteria (issue).** (1) A clean trusted control has a matching analysis ID, successful gate and
> zero issues; reviewers can see the exact required checks and actual branch protection; all contributing source
> sets are analyzed. (2) A single minor issue, an accepted finding used to hide a defect, missing analysis or
> stale evidence cannot clear promotion; a fork receives no credential; demonstrate the boundary below 20 new
> lines. (3) Record a clean control and failing controls with redacted run links and operator-confirmed cost
> limits; retain the prior gate until the new check is proven.

## Bound decisions (from the operator handoff; do not re-ask)

- **BD-1** Start from current main (`d304d725`); preserve the active ruleset and all branch protections.
- **BD-2** No organization-default changes; no credential exposure; no secret values in evidence.
- **BD-3** Required GitHub approvals are 0 (owner change); Ocelle review remains required. The ruleset also
  requires extra approval for unattributed changes; the mission PR carries the repo's co-author attribution
  so it is not unattributed.
- **BD-4** Shared scanner settings must be coordinated with other open PRs (dependabot #49 touches the
  build). #49 bumps quarkus/junit-bom/wrapper on the same build files; the classpath probe evidence
  (research.md P1) is valid only for the pre-#49 dependency set. If #49 merges first, re-probe classpaths
  and re-check lockfile/verification-metadata implications before landing; the mission must not land on top
  of #49's tree without that re-probe.
- **BD-5** A synthetic blocker already failed the gate; that does not demonstrate minor-issue or accepted-finding
  behavior. Do not reproduce the synthetic secret.
- **BD-6** Spec Kitty 3.2.7; Ocelle review process; focused branch; BLUF pull request.
- **BD-7** The orphaned Sonar control branch no longer exists on origin (verified 2026-12-28: no sonar-named
  remote branch); nothing to delete. Branch deletion remains out of scope.
- **BD-8** Do not accept genuine findings or change a production issue to run a control; disposable synthetic
  data only for controls.

## User Scenarios & Testing *(mandatory)*

### User Story 1 — Promotion cannot pass on incomplete, stale or mismatched evidence (Priority: P1)

As a release manager, I want the promotion check to refuse any analysis that is not bound, by construction and
by verification, to this repository, this PR and this revision, and to enforce every charter threshold, so
that a green draft can never substitute for complete SonarQube Cloud evidence.

**Why this priority**: this is the core defect: `ci/sonar.py` today checks only overall gate status and
`new_violations`; everything else (project, revision, PR binding, coverage, duplication, hotspots, accepted
debt, staleness) is unenforced.

**Independent Test**: offline regression fixtures feed `ci/sonar.py` decision inputs (task report, ce/task,
project_status payloads) covering missing, incomplete, stale and mismatched cases; each must exit non-zero
for the recorded reason without any network access.

**Acceptance Scenarios**:

1. **Given** a well-formed task report whose analysis belongs to a different project key, **When** the check
   runs, **Then** it fails with a project-mismatch reason.
2. **Given** an analysis recorded for a different revision or a different PR/branch than the one being
   promoted, **When** the check runs, **Then** it fails with a binding-mismatch reason.
3. **Given** a gate payload that omits one of the always-present conditions (the three ratings, hotspot
   review, new issues), **When** the check runs, **Then** it fails closed. **Given** the payload omits a
   coverage or duplication condition, **Then** it fails only when the PR diff shows at least 20 new lines
   of Java source in the analyzed source sets (the fudge-factor boundary, amended DM-6: the counter covers
   the code the metric covers — docs/Python/fixtures cannot hide Java violations); below that, absence is
   legitimate and recorded as such.
4. **Given** a passing gate with `new_violations = 0`, **When** any other required condition is above its
   threshold, **Then** promotion fails even though ratings pass.
5. **Given** valid, complete, fresh evidence bound to the current PR and revision, **When** the check runs,
   **Then** it passes and logs only safe identifiers.

---

### User Story 2 — The Java analyzer gets real classpaths (Priority: P1)

As a maintainer, I want the SonarQube Cloud Java analysis to receive the Gradle-resolved compile and test
classpath entries for all four modules plus test fixtures, so that type resolution works and no unresolved
imports/types are reported.

**Why this priority**: the established main analysis warned twice about missing `sonar.java.libraries` and
`sonar.java.test.libraries` and reported unresolved imports/types; without this the analysis quality is
degraded and the gate is partly blind.

**Independent Test**: after the change, the scanner's own log shows the supplied classpath properties were
resolved with the expected entries (proof is the resolution line, never warning absence: an invalid entry is
silently ignored and suppresses the warning), no unresolved imports/types are reported for the indexed files,
and the scanner log inventory matches the source-set inventory.

**Acceptance Scenarios**:

1. **Given** a fresh checkout, **When** the classpath export task runs, **Then** per-module compile and test
   classpath entries are resolved by Gradle in-job and exported as comma-separated absolute runner-local
   paths; the committed `sonar-project.properties` never embeds home-directory paths. The export step sits
   after the Gradle build step and before the scan step and is draft-gated like the other SonarQube Cloud
   steps.
2. **Given** the resolved entries supplied to the scan as `sonar.java.libraries` /
   `sonar.java.test.libraries` (comma-separated jar paths via scan-action args),
   **When** a trusted analysis runs, **Then** the scanner log shows both properties resolved with the
   expected entries and type resolution succeeds.
3. **Given** the inventory re-derived at the final revision (baseline: 68 tracked Java files across
   main/test/testFixtures of four modules; per-module breakdown in research.md), **When** the scanner log is
   compared with it, **Then** every contributing Java source set is accounted for, and the non-Java gap
   (`tools/` automation and other non-Java directories) is closed by an explicit owner decision via Decision
   Moment — an exemption does not silently satisfy "all contributing source sets are analyzed".

---

### User Story 3 — Negative controls prove the gate catches what it claims (Priority: P2)

As a security reviewer, I want demonstrated failing controls — a single minor issue, an accepted finding used
to hide a defect, missing/stale/mismatched analysis — so that I can trust the gate blocks promotion in each
case.

**Why this priority**: the charter requires red-first evidence and plants for every gate; the issue acceptance
criteria name these controls explicitly.

**Independent Test**: each control runs as a disposable synthetic change through the real check; the failing
control is captured first, then the passing result, then a regression run (the issue's mandated ordering,
verifiable from run links and timestamps); each fails for the recorded reason; synthetic accepted findings
cannot conceal new debt. Minor-finding rule selection is limited to an active, harmless, deterministic rule;
a project-specific SonarQube Cloud profile requires owner approval via Decision Moment (C-008).

**Acceptance Scenarios**:

1. **Given** one harmless, deterministic minor issue on new code and otherwise passing ratings, **When** the
   gate is evaluated, **Then** promotion is blocked (new issues of any severity are zero-tolerance).
2. **Given** a synthetic finding marked accepted on new code plus separate new debt, **When** the gate is
   evaluated, **Then** the acceptance cannot conceal the new debt; the check fails.
3. **Given** a change below and at the quality-gate fudge-factor boundary (duplication ignored until 20 new
   lines; coverage until 20 new lines to cover), **When** metrics are evaluated, **Then** behavior at both
   sides is demonstrated, including the omitted-metrics case, and the small-diff handling is documented.
4. **Given** a fork pull request, **When** CI runs, **Then** no sensitive credential is reachable and promotion
   is blocked without trusted evaluation.

---

### User Story 4 — A clean trusted control on the final revision (Priority: P2)

As an operator, I want one clean control run on the final revision with sanitized evidence, so that I can see
the exact required checks, actual branch protection, analysis ID and cost against the charter targets.

**Why this priority**: the issue requires a recorded clean control with redacted run links and
operator-confirmed cost limits, retaining the prior gate until the new check is proven.

**Independent Test**: the control run on the final SHA shows matching analysis ID, gate OK, zero new issues,
and `tools/ci_minutes` output within or explicitly gapped against the charter targets (5/10 draft, 12/30 ready).

**Acceptance Scenarios**:

1. **Given** the final revision, **When** the trusted control runs, **Then** the recorded evidence names the
   exact SHA, analysis ID, gate conditions, source coverage and negative-control outcomes.
2. **Given** the measured runs, **When** `tools/ci_minutes` reports, **Then** elapsed and runner minutes are
   compared with the charter targets and any gap is reported explicitly; no service is purchased and no budget
   is increased.

---

### Edge Cases

- The scanner task report is absent, truncated, or points at a finished-but-foreign compute task → fail closed.
- The quality-gate API omits a coverage or duplication condition → legitimate only below the fudge-factor
  boundary (fewer than 20 new Java-source lines in the PR diff's analyzed source sets, DM-6); at or above
  it, omission is incomplete evidence and fails closed. Omission of any always-present condition (ratings,
  hotspot review, new issues) always fails closed.
- The analysis predates the current push (stale revision) → fail; re-analysis is required.
- A PR converted from draft to ready re-triggers analysis; evidence from the draft event must not be reused.
- `new_violations` reports a non-numeric or missing `actualValue` → fail.
- A gate condition exists but with `status` missing → fail.
- Fork PR: secrets are unavailable by construction; the promotion step must still fail explicitly, not skip.
- Dependabot PR #49 changes build dependencies concurrently; scanner-setting changes must not collide with
  it (BD-4 landing rule applies).

## Requirements *(mandatory)*

### Functional Requirements

| ID | Title | User Story | Priority | Status |
|----|-------|------------|----------|--------|
| FR-001 | Analysis binding check | As a release manager, I want `ci/sonar.py` to bind the analysis to the expected project (task report + `ce/task` componentKey), the current PR event and the tested revision by construction (same job, fresh task report, SUCCESS status, freshness window) — `ce/task` carries no revision field — so that foreign or stale evidence cannot clear promotion. A live probe of how PR analyses are recorded precedes the binding check. | High | Open |
| FR-002 | Full threshold enforcement | As a release manager, I want the check to enforce zero new issues of all severities, zero new accepted debt, all new hotspots reviewed, ≥90% new coverage and ≤3% new duplication independently of ratings, so that a passing rating cannot substitute. | High | Open |
| FR-003 | Classpath supply | As a maintainer, I want Gradle-resolved compile/test classpath entries supplied to the Java analyzer as comma-separated absolute jar paths via `sonar.java.libraries`/`sonar.java.test.libraries` (scan-action args, generated in-job after the Gradle step and draft-gated), never as a file path, so that type resolution succeeds for all modules. | High | Open |
| FR-004 | Source-set inventory | As a maintainer, I want an inventory of all contributing source sets compared with the scanner log, and the non-Java gap (`tools/` automation and other non-Java directories) closed by an explicit owner decision via Decision Moment whose closure gates the "all contributing source sets are analyzed" criterion, so that the criterion is auditable and an exemption cannot silently satisfy it. | High | Open |
| FR-005 | Offline regression fixtures | As a reviewer, I want offline fixtures for every refusal path (missing, incomplete, stale, mismatched, omitted-metric, both sides of the fudge-factor boundary), stored in a form `ci/validate.py` tolerates (non-`.json` extension such as `.payload`, or generated untracked fixtures, because validate.py JSON-parses every tracked `*.json`), so that the decision logic is testable without network. | High | Open |
| FR-006 | Fork isolation | As a security reviewer, I want fork PRs to receive no sensitive credential and to be unable to promote without trusted evaluation, demonstrated end to end. | High | Open |
| FR-007 | Negative controls | As a security reviewer, I want demonstrated controls for a single minor issue and for accepted findings concealing new debt, using disposable synthetic data only. | High | Open |
| FR-008 | New-code boundary | As a maintainer, I want handling demonstrated below and at the quality-gate fudge-factor boundary (duplication ignored until 20 new lines; coverage until 20 new lines to cover), including omitted metrics, with small-diff handling documented. | Medium | Open |
| FR-009 | Clean trusted control | As an operator, I want a clean control on the final revision recorded with sanitized run links, exact SHA, analysis ID, gate conditions, negative-control outcomes, and the commands and fixture versions bound to the tested commit. | High | Open |
| FR-010 | Cost measurement | As an operator, I want elapsed and aggregate runner minutes measured via `tools/ci_minutes` and compared with charter targets, with the operator's actual spending limit confirmed separately. | Medium | Open |
| FR-011 | Contributor guidance | As a contributor, I want the CHANGELOG and the README/docs gate wording updated to describe the new promotion behavior, so that public guidance matches the shipped gate. | High | Open |

### Non-Functional Requirements

| ID | Title | Requirement | Category | Priority | Status |
|----|-------|-------------|----------|----------|--------|
| NFR-001 | Fail-closed | Every missing, incomplete, malformed or mismatched evidence element causes a non-zero exit; no default-pass path exists. | Security | High | Open |
| NFR-002 | Credential hygiene | No secret value appears in any log, artifact, evidence file or PR body; only safe identifiers (keys, IDs, SHAs, metric names, numbers). | Security | High | Open |
| NFR-003 | Untrusted builds credential-free | Fork PR executions receive no `SONAR_TOKEN` or other sensitive credential, by construction and by demonstration. | Security | High | Open |
| NFR-004 | Offline testability | The decision logic in `ci/sonar.py` is exercisable offline via fixtures (no network in unit tests). | Reliability | High | Open |
| NFR-005 | Public build preserved | The build remains buildable from public inputs only; no private dependency is introduced. | Compatibility | High | Open |
| NFR-006 | Cost awareness | Additional hosted controls run only after the operator confirms the spending limit; measured minutes are reported against charter targets (5/10 draft, 12/30 ready). | Operational | Medium | Open |
| NFR-007 | Metadata-only collection preserved | The mission does not modify metadata-collection code; allowlisted-metadata-only collection (charter risk boundary) is preserved unchanged. | Compatibility | High | Open |

### Constraints

| ID | Title | Constraint | Category | Priority | Status |
|----|-------|-------------|----------|----------|--------|
| C-001 | No org-default changes | Organization settings, org secrets and the ruleset stay as they are; live SonarQube Cloud settings changes are coordinated separately. | Technical | High | Open |
| C-002 | No paid SonarQube Cloud tier requirement | No paid SonarQube Cloud tier requirement and no policy exceptions are introduced. | Business | High | Open |
| C-003 | Retain prior gate | The existing gate and checks stay in force until the new check is proven; no weakening at any step. | Technical | High | Open |
| C-004 | Repo hygiene | New/changed `.java` carries the EUPL-1.2 SPDX header and no tabs; workflow actions stay commit-pinned; runners stay `ubuntu-24.04`; `ci.yml` keeps the step name `Require Sonar configuration for promotion` and the simple job shape `tools/ci_minutes` recognizes (enforced by `ci/validate.py` and the actionlint run in `ci/check-tools.sh`). | Technical | High | Open |
| C-005 | No suppressions | No `NOSONAR`, `@SuppressWarnings` or blanket acceptance is used to make a control pass. | Technical | High | Open |
| C-006 | Synthetic controls only | Controls use disposable synthetic data; genuine findings are never accepted and production issues are never modified to run a control. | Business | High | Open |
| C-007 | Legal scope | This mission makes no AI Act role or high-risk claims; no legal analysis beyond the charter boundary is required. | Regulatory | Low | Open |
| C-008 | Operator decisions | Discovery questions and live-setting changes go to the operator as multiple choice, recorded as Decision Moments. | Process | High | Open |

### Key Entities

- **Promotion**: a non-draft pull-request merge into `main` under the Protect main ruleset, gated by the
  `verify` and `codeql` required checks; the SonarQube Cloud promotion steps run inside the `verify` job.
  One term throughout this spec.
- **Trusted analysis**: a non-draft, non-fork analysis bound to the expected project, PR and revision, per
  the `ci.yml` promotion guards; untrusted (fork) runs receive no credentials.
- **Analysis evidence**: `ceTaskId` → `analysisId`; project key (`componentKey`); PR number / branch; gate
  conditions with metric key, status, actual value, threshold. `ce/task` carries no revision field; the
  revision binding is by construction (same-job freshness + checkout identity), documented as such.
- **Gate conditions (always-present set)**: the three new-code ratings, `new_security_hotspots_reviewed`
  = 100, `new_violations` = 0 (live gate verified 2026-12-28, research.md P4). `new_coverage` ≥ 90 and
  `new_duplicated_lines_density` ≤ 3 appear from 20 new lines up (fudge factor above). Zero new accepted
  debt is not a gate condition; it is enforced independently via `api/issues/search` (accepted issues on
  new code = 0). The charter's unqualified 3% duplication target is enforced as the new-code metric per
  issue #16 and the live gate. Exact metric keys are read from the live gate before enforcement is written.
- **Source-set inventory**: module × source set (main/test/testFixtures) × file count × analyzed flag.
- **Control record**: control name, expected outcome, actual outcome, run link (sanitized), SHA, analysis
  ID, commands and fixture versions bound to the tested commit.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: On the final revision, a clean trusted control records: exact SHA, analysis ID, gate conditions
  with actual values, zero new issues, and a passing overall gate — with the analysis bound by construction
  to that PR and revision (fresh same-job task report; `ce/task` SUCCESS + componentKey match; `ce/task`
  carries no revision field), and the commands and fixture versions bound to the tested commit.
  Interpretation note: the issue's "zero issues" is read as "zero new issues" per the charter's
  quality-gates wording.
- **SC-002**: Every negative control (single minor issue; accepted-finding concealment; missing analysis;
  stale evidence; mismatched project/PR/revision; omitted metric; fork promotion) exits non-zero with the
  recorded reason; none passes. The evidence ordering (failing control first, then passing result, then
  regression run) is verifiable from run links and timestamps.
- **SC-003**: The scanner's own log shows `sonar.java.libraries` and `sonar.java.test.libraries` resolved
  with the expected entries (proof is the resolution line, never warning absence), and zero unresolved
  imports/types across all indexed Java files; inventory counts are re-derived at the final revision and
  match research.md's per-module breakdown (baseline: 68 tracked Java files).
- **SC-004**: The offline regression suite for the check logic passes without network and covers every FR-005
  refusal path.
- **SC-005**: `tools/ci_minutes` output for the control runs is recorded against the charter targets; any gap
  (including the operator's actual spending limit vs the charter targets) is reported explicitly.
- **SC-006**: The PR shows the exact required checks (`verify`, `codeql`) — the SonarQube Cloud promotion
  steps run inside the existing `verify` job; no new required check or ruleset entry is added — and the
  actual branch protection to reviewers, with the prior gate retained until the new check is proven.
- **SC-007**: CHANGELOG.md carries an Unreleased entry and the README/docs gate wording describes the new
  promotion behavior at the final revision.