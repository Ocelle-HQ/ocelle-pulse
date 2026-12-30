# Decision Moment `01MAZG9YFSX1PJC1484X6V2Q5B`

- **Mission:** `promotion-gates-01MAYK8Z`
- **Origin flow:** `plan`
- **Slot key:** `pg05-fudge-counter`
- **Input key:** `pg05-fudge-counter`
- **Status:** `resolved`
- **Created:** `2026-12-28T23:38:24.121916+00:00`
- **Resolved:** `2026-12-28T23:38:25.255693+00:00`
- **Resolved by:** `operator (multiple choice)`
- **Opened by:** `cli`
- **Other answer:** `false`

## Question

Fudge-boundary counter refinement: all-diff lines (3972) fails the clean control on a legitimate new_coverage omission (no new Java code). Refine to count only new Java-source lines?

## Options

- java-lines
- zero-java-exception
- halt

## Final answer

java-lines — count only new Java-source lines in the analyzed source sets; spec erratum + WP02 round 3

## Rationale

_(none)_

## Change log

- `2026-12-28T23:38:24.121916+00:00` — opened
- `2026-12-28T23:38:25.255693+00:00` — resolved (final_answer="java-lines — count only new Java-source lines in the analyzed source sets; spec erratum + WP02 round 3")
