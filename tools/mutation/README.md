# Does the expiry test catch an inclusive deadline?

A session loses availability at the exact instant its evidence expires. This local [Pulse #18](https://github.com/Ocelle-HQ/ocelle-pulse/issues/18) diagnostic checks whether the existing Java test catches a one-tick error in that decision.

From the repository root on Linux or macOS, use JDK 25 on PATH and in JAVA_HOME, Python 3.10+, Git and curl. Allow access to Maven Central and the Gradle wrapper distribution.

```sh
python3 tools/mutation/diagnose.py
python3 tools/mutation/diagnose.py --base origin/main
```

The first command always requests the trial. The second skips it if the domain, diagnostic and build inputs match the selected commit. It includes local tracked and untracked changes. A revision marked with local changes describes a working copy. Rerun on a clean commit for release evidence.

## What to look for

`Sessions.consensus` excludes a reading when `now.compareTo(reading.deadline()) >= 0`. This expresses the same rule as `!now.isBefore(reading.deadline())` and exposes the comparison to PIT's conditional boundary mutator. The mutation changes `>=` to `>`, keeping the reading for one extra nanosecond.

The diagnostic excludes observation admission and checkpoint retention comparisons, which are outside the expiry decision. The launcher compiles the domain and isolates `SessionTest.expiryIsExclusive` in a temporary directory. It removes the other test annotations in both copies to keep unrelated tests from masking the control. The control drops just the three deadline assertions. Both copies keep the positive check one nanosecond before expiry. The actual checkout retains every assertion.

| Trial on JDK 25.0.5.1 with PIT 1.31.1 and JUnit 5 plugin 1.2.3 | Expected observation | Local PIT time |
| --- | --- | --- |
| Weakened control | SURVIVED | 3.406 s |
| Reference | KILLED by SessionTest.expiryIsExclusive | 1.981 s |

The development run took 19.681 seconds including preparation on the [#19](https://github.com/Ocelle-HQ/ocelle-pulse/pull/19) domain baseline `abdc622` with the comparison and diagnostic added. These are local timings. The launcher prints the current revision, source line and timings for each run.

A reference survivor calls for inspection of the deadline assertions and production rule. A killed control means another check still detects the mutation. Both are inconclusive for this experiment. Missing tools, checksum failures, timeouts, changed source shapes, extra mutants and unexpected test identities also yield `MISSING EVIDENCE` and exit 1. An explicit `SKIPPED` exits 0 without a result.

## Cost and verification

One PIT worker runs each leg in sequence with a shared 180-second budget including setup. The helper loads the locked test classpath through Gradle only on request. The launcher checks six Maven artifacts against pinned SHA-256 values before execution. Temporary classes, downloads and reports are discarded. No workflow schedules the diagnostic and no mutation score governs merging.

Run the offline launcher tests and the normal domain suite separately.

```sh
python3 -B -m unittest discover -s tools/mutation
./gradlew :pulse-domain:check
```
