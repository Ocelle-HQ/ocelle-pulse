---
affected_files: []
cycle_number: 1
mission_slug: promotion-gates-01MAYK8Z
reproduction_command:
reviewed_at: '2026-12-30T02:18:17Z'
reviewer_agent: user
wp_id: WP05
---

# WP05 review — changes requested (evidence-accuracy defects)

The hosted-control record itself verifies: all 16 cited run IDs resolve and bind to the claimed
commits (gh run view spot-check), T024 log carries analysisId 86d71d9c-d1c8-40a2-accf-19835f6acf8f,
ceTaskId AaLElkYNlzNGYzaWdhsP, newLines=0 and both fudge-boundary omission notes; regression run
52658100815 carries dc1391c6-3efc-4f6e-9a29-52b4f6a59d39; T022 runs show 6/7→7/7 match=True +
CONTROL VERDICT; fork ready run shows the guard ::error:: before any scan; inventory re-verified at
df6ce56 (81 = 44 main + 35 test + 2 testFixtures; origin/main 81; Java diff vs main 0); ci_minutes
reproduces (ready 153 s / 4.567 ≈ 4.57; draft 82 s / 1.367 ≈ 1.37); sanitization clean (no /home/
paths, tokens, emails, canary in evidence.md or PR #77 body); frozen surfaces untouched
(df6ce56..HEAD = kitty-specs only; validate.py rc=0, check-tools.sh rc=0, unittest re-run green);
DM-1..DM-11 ULIDs/answers match decisions/; OC_ALLOW bullets match the executed per-commit scopes
(bc4c448 empty as recorded); fork deleted (repo unresolvable), PR #78 closed, control commits exist
only on the mission branch; SC-002 ordering verifiable from timestamps. Three factual defects in the
evidence artifacts must be fixed before merge — all in the same files, all cheap:

**Issue 1 (blocking)**: evidence.md lines 13 and 27 state the offline suite is "29 tests" — at the
tested commit df6ce56 it is **40 tests** (verified: `git show df6ce56:ci/test_sonar.py | grep -c
"def test_"` = 40; `python3 -B -m unittest discover -s ci` → "Ran 40 tests … OK"; and the very run
log evidence.md cites, 52655221790, prints "Ran 40 tests"). The 29 is the preparation-round count
(2026-12-28, pre-WP02-r2); WP02 rounds 2–3 (aa4ae8f/965437a, 125095d/e976413) landed before the
evidence assembly and took the suite 29→36→40 (WP02 round-3 review records "40 tests OK"). FR-009
requires commands and fixture versions bound to the tested commit — fix both occurrences to 40.

**Issue 2 (blocking)**: evidence.md line 18 contains an unresolved template placeholder —
`report.py draft 52400172389 <security-run>`. The draft-era Security run (52400172392) was
*skipped* (draft-gated), so no second run id exists; `report.py draft` answers "security run
unavailable" / comparison "incomplete". Record the skip (with the run id) in place of the
placeholder. The recorded 82 s / 1.37 runner-min figures reproduce from the Pulse run alone and are
within target — only the command line needs resolving.

**Issue 3 (blocking)**: WP05 Activity Log (line 203) claims "repo gates verified green in the
preparation round at the same tree" — the tree was **not** the same: WP02 r2/r3, the DM-6 erratum
(793aae9) and 7900e07 merged between the preparation round (12-28) and the evidence assembly
(12-30); the 29→40 test-count change is the proof. Restate as "gates re-verified at the tested tree"
(reviewer re-ran them: 40 tests OK, validate.py 0, check-tools.sh 0) or drop the "same tree" claim.
(The prep-round entry's own "Ran 29 tests" at line 160 is historically accurate — leave it.)

**Non-blocking (fix opportunistically in the same pass)**:
- FR-010 "13 Pulse CI branch runs" omits the cancelled draft-era Pulse CI run 52400550991 (f9404f3,
  superseded seconds later by the T020 push) while counting another cancellation ("fix-push
  cancelled"); the two evidence-commit runs (52658100815, 52658484656) are recorded in the
  regression row. Spend impact immaterial (cancelled ≈ 0 runner-min); cap-16 holds under any
  reading. Align the enumeration or add a one-line note.
- tasks.md's Decisions table still stops at DM-6 (coord copy at DM-3); DM-7..DM-11 live only in
  decisions/ and the evidence table. Extending it is coordination-level (WP05's scoped tasks.md
  edits were the OC_ALLOW bullets + T022 note), so not required here — flagging for the mission
  record.
