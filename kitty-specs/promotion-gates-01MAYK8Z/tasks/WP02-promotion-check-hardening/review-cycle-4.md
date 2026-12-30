---
affected_files: []
cycle_number: 4
mission_slug: promotion-gates-01MAYK8Z
reproduction_command:
reviewed_at: '2026-12-28T23:40:14Z'
reviewer_agent: user
wp_id: WP02
---

# WP02 rejection feedback — round 3: DM-6 fudge-counter erratum

Hosted control re-run 52404377039 (after the round-2 binding fix): binding now passes; the check
refused with `condition: new_coverage omitted at 3972 new lines (fudge boundary 20)` — a LEGITIMATE
omission: the 3972-line diff is specs/docs/Python/fixtures; the diff adds no new Java code (Java
diff +2 comment lines), so Sonar omits new_coverage by design. The spec's literal all-file counter
contradicts the clean-control AC.

Operator decision DM-6 (01MAZG9YFSX1PJC1484X6V2Q5B): count only new Java-source lines in the
analyzed source sets. Spec erratum applied (spec.md FR-3 + edge cases; tasks.md Rulings).

## Required fix (ci/sonar.py + tests)

1. The fudge-aware omission counter counts added lines in the PR diff / push range restricted to
   Java source files of the analyzed source sets (the four modules' src trees per
   sonar-project.properties — pulse-domain/pulse-local/pulse-sqlite/pulse-quarkus, main/test/
   testFixtures). Non-Java paths (docs, kitty-specs, *.py, fixtures, build files) do not count.
2. Behavior at/above 20 counted Java lines unchanged (fail closed); below → omission legitimate +
   recorded as such (existing note path).
3. Push mode: same counter over the push range.
4. Tests: update both fudge-boundary sides to Java-line counting; add a case where a large
   non-Java diff with an omitted metric passes (the legitimate-omission case, 52404377039 shape);
   keep the AS5 passing path + all refusal paths green; red-first for the new plants.
5. Full local suite (unittest discover -s ci) + check-tools + validate.py; Activity Log round-3
   section appended.

Do NOT touch Session.java (control commit eb2ebca stays until the re-run proves the S1135 refusal).