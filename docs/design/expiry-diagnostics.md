# Demonstrate the expiry decision with a focused mutation

A reviewer needs evidence that the suite detects an agent remaining available at the instant its evidence expires. [Issue #18](https://github.com/Ocelle-HQ/ocelle-pulse/issues/18) asks for a “locally repeatable command and a bounded advisory execution when relevant sources change.” The [charter](../../.kittify/charter/charter.md) makes mutation testing diagnostic. The [session model](https://github.com/Ocelle-HQ/ocelle-pulse/issues/3) supplies the exclusive deadline.

## Requirements

- FR-1 Exercise the actual Sessions.consensus expiry decision with PIT on Java 25. Preserve the existing rule that evidence at or after its deadline cannot establish availability. Retain the instant immediately before expiry as a positive case.
- FR-2 Isolate SessionTest.expiryIsExclusive in a disposable workspace. Run a weakened control without its equality assertions before the reference with those assertions intact. The same boundary mutant must survive the control and be killed by the reference.
- FR-3 Report revision, decision, test, JDK and engine versions, and measured durations. Show skipped or missing evidence explicitly on unchanged inputs, missing tools, checksum mismatch, timeout, missing mutants or inconclusive outcomes.
- NFR-1 Limit the local run to one PIT worker, a bounded runtime and opt-in execution. Support a base revision to skip unrelated changes.
- C-1 Preserve the public Java build and test suite, JaCoCo and Sonar requirements. No workflow edits, automatic schedule, mutation threshold, generated-code targets or release gate.

## Success criteria

- SC-1 A change allowing equality survives the weakened control and fails the exact reference test. Record measured runtime for both legs and identify the same source location.
- SC-2 A failing or absent engine, wrong test, unrelated mutant or invalid report cannot produce a positive diagnosis. Rerun the unmodified domain tests and coverage.
- SC-3 Show a reproducible local command and an unchanged-input control. Keep diagnostics advisory even on success. A survivor triggers a review of the decision and the assertion.
