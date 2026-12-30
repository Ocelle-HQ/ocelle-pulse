# Post-spec squad record — promotion-gates

Point-cut: post-spec. Question: is spec.md (Ocelle-HQ/ocelle-pulse#16 mandate) feasible, complete,
collision-free and traceable? Artifact: kitty-specs/promotion-gates-01MAYK8Z/spec.md (squad-reviewed
from 3cf08ea, corrected at aefacdc + cosmetic fix in the record commit).

## Lens roster

| Round | Seat | Profile | Harness model | Source |
|---|---|---|---|---|
| R1 L1 | CI/supply-chain feasibility | architect-alphonso | task agent (configured tier) | /tmp/bsk-pg-spec-squad/R1-L1-architect.md |
| R1 L2 | anti-laziness / mandate coverage | reviewer-renata | task agent (configured tier) | R1-L2-reviewer.md |
| R1 L3 | blast radius / collision | paula-patterns | task agent (configured tier) | R1-L3-patterns.md |
| R1 L4 | traceability / terminology | lexical-larry | task agent (configured tier) | R1-L4-traceability.md |
| R2 | merge/dedupe/verify | synthesizer-sam | task agent (configured tier) | R2-merged.md |
| R3 A | REJ-row refutation | reviewer-renata | task agent (configured tier) | R3-refute-a.md |
| R3 B | FIX-row refutation | reviewer-renata | task agent (configured tier) | R3-refute-b.md |
| R4 | fixer (phase author) | orchestrator | — | /tmp/bsk-pg-spec-squad/R4-dispositions.md |
| R5 | anchored verify + fresh sweep | reviewer-renata | reviewer agent (configured tier) | R5-r1.md |

Rulings: (1) The ground-rule routing table names Sonnet/Opus seats; this machine exposes one
configured tier, so every seat ran on the configured tier — recorded departure per the ocelle
ground rules. (2) R5 observation accepted: the fail-closed omission rule keys on ≥20 new lines in
the PR diff for BOTH coverage and duplication (conservative proxy; Sonar's coverage condition uses
new-lines-to-cover) — implementers must not conflate the counters in the "both sides" fixtures.

## Round summary

- R1: 34 findings (L1:5, L2:7, L3:8, L4:14); all four lenses PASS_WITH_FINDINGS; none HALT.
- R2: 27 unique entries — 25 FIX (15×SEV3, 6×SEV2, 4×SEV1), 0 DECISION, 2 REJ; no residual sev4-5.
- R3: A — both REJs stand (tools count corrected; live gate carries all seven conditions per P4),
  PASS, 0 new findings. B — 25/25 FIX rows survive independent re-probe; +1 new (N-1, SEV2: US2
  Independent Test repeated the refuted warning-absence proof); PASS.
- R4: all 26 surviving rows applied to spec.md/research.md (commit aefacdc); dispositions in
  R4-dispositions.md; errata E-1 (research P1 classpath decision corrected by P5), E-2 (spec
  self-corrections).
- R5: 25 VERIFIED, 1 PARTIAL (M-18 timeout-headroom clause deferred to plan, SEV2), 0 REGRESSED;
  +1 cosmetic P3 (fudge cross-reference direction, fixed in this record's commit); PASS.

## Operator decisions

None this phase (R2 returned 0 DECISION items; the "zero issues" = "zero new issues" reading is
recorded as an interpretation note under SC-001, not an operator answer). No Decision Moments
opened; no DM ULIDs.

## R6 verdict

**PASS** — no residual sev4-5 anywhere; the single partial (M-18) is SEV2 and below the sev4+
HALT threshold; no anchored item regressed at sev4+.

## Carried to next phase (plan)

1. M-18 deferred piece: `verify` job `timeout-minutes: 12` headroom for the classpath-export step
   (~38 s warm per P1) plus the extra gate API calls — decide placement/timeout at plan.
2. FR-001 prerequisite: live probe of how PR analyses are recorded (PR analysis vs main-branch
   analysis) — first technical task; needs the token (CI-side or maintainer); binding-by-construction
   wording stands regardless.
3. FR-004: tools/ + other non-Java directories — analyze vs formal exemption is an owner decision
   via Decision Moment during implementation; SonarQube Cloud Python availability depends on plan
   (C-002: no paid tier).
4. Minor-finding control rule: java:S1135 (TODO tags, MINOR) is the candidate; confirm activation
   in the project's profile (needs token/maintainer) before the hosted control.
5. BD-4 landing rule: dependabot #49 dependency-set caveat; re-probe before landing on top of #49.
6. C-004: keep the literal step name "Require Sonar configuration for promotion" and the simple
   ci_minutes-recognized job shape in any workflow edit.