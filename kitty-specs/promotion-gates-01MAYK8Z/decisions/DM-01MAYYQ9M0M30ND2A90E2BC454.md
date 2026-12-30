# Decision Moment `01MAYYQ9M0M30ND2A90E2BC454`

- **Mission:** `promotion-gates-01MAYK8Z`
- **Origin flow:** `plan`
- **Slot key:** `non_java_scope`
- **Input key:** `non_java_scope`
- **Status:** `resolved`
- **Created:** `2026-12-28T18:31:07.136780+00:00`
- **Resolved:** `2026-12-28T18:31:14.258157+00:00`
- **Resolved by:** `operator (multiple choice)`
- **Opened by:** `cli`
- **Other answer:** `false`

## Question

FR-004: analyze tools/ (33 tracked .py, currently unanalyzed) or record a formal exemption? Source-confirmed: analyzing Python without a coverage pipeline self-blocks the >=90% new_coverage gate on Python-touching PRs; C-002 forbids a paid tier.

## Options

- exempt
- analyze
- defer

## Final answer

exempt — formal recorded exemption for tools/ and other non-Java directories

## Rationale

Source-confirmed coverage self-block risk; C-002 no paid tier; decision record closes AC(1) with the inventory comparison.

## Change log

- `2026-12-28T18:31:07.136780+00:00` — opened
- `2026-12-28T18:31:14.258157+00:00` — resolved (final_answer="exempt — formal recorded exemption for tools/ and other non-Java directories")
