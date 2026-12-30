# Decision Moment `01MAYYQ7F4SF6FS9Q8D9ZH54C6`

- **Mission:** `promotion-gates-01MAYK8Z`
- **Origin flow:** `plan`
- **Slot key:** `ci_spending_limit`
- **Input key:** `ci_spending_limit`
- **Status:** `resolved`
- **Created:** `2026-12-28T18:31:04.932319+00:00`
- **Resolved:** `2026-12-28T18:31:12.316964+00:00`
- **Resolved by:** `operator (multiple choice)`
- **Opened by:** `cli`
- **Other answer:** `false`

## Question

Confirm the org CI spending cap is in effect and sufficient for ~8 hosted runs (1 probe + ~6 controls + 1 clean control) before any hosted action (NFR-006)?

## Options

- proceed
- review
- pause

## Final answer

proceed — cap in effect; run the planned hosted actions

## Rationale

Charter targets compared per run; stale runs auto-cancel.

## Change log

- `2026-12-28T18:31:04.932319+00:00` — opened
- `2026-12-28T18:31:12.316964+00:00` — resolved (final_answer="proceed — cap in effect; run the planned hosted actions")
