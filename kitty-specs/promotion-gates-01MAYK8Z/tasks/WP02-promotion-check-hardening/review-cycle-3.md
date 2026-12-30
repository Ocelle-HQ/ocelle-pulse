---
affected_files: []
cycle_number: 3
mission_slug: promotion-gates-01MAYK8Z
reproduction_command: spec-kitty agent tasks move-task WP02 --to approved --mission promotion-gates-01MAYK8Z
reviewed_at: '2026-12-28T23:00:34Z'
reviewer_agent: user
wp_id: WP02
---

Approved by user: Round-2 review passed: merge-ref binding fix correct. PR mode now requires head SHA present + ancestor of checked-out revision (git merge-base --is-ancestor; unanswerable -> fail closed); workspace HEAD == GITHUB_SHA in both modes; push after==GITHUB_SHA unchanged; all other binding fields untouched; event-pr.payload models merge-ref (head 7777 != checkout). Gates re-run independently: unittest 36 OK, check-tools rc=0, validate.py rc=0; red-first driver 24/24 RED + control GREEN incl. merge-ref-equality-regression plant; real git predicate proven locally (True/False/None + workspace HEAD). Frozen surfaces untouched (ci.yml/.github/sonar-project.properties empty diff); scope confined to owned files; AS5 passing path + identifier-only logging intact. Non-blocking: main() computes head_is_ancestor before the isinstance(pull, dict) guard, so a malformed non-dict pull_request event would traceback rather than record a refusal (still fail-closed; GitHub never emits that shape).
