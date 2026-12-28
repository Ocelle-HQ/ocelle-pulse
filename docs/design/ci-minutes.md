# Measure CI time for Pulse pull requests

A reviewer can see a green check in five minutes while two parallel jobs consume ten runner-minutes. [Issue #17](https://github.com/Ocelle-HQ/ocelle-pulse/issues/17) asks us to “Summarize wall time and total job execution time separately per revision and attempt. Label partial data.” The [charter](https://github.com/Ocelle-HQ/ocelle-pulse/blob/5c7eb30/.kittify/charter/charter.md) sets separate targets for draft and ready PRs.

## Requirements

- FR-1 Report one explicitly selected PR stage and head revision across its Pulse CI and Security run IDs. Include every numbered attempt for each selected run. Keep draft and ready events distinct even on the same SHA.
- FR-2 Show attempt windows, combined elapsed time from earliest executing job start to last finish, and summed job durations including overlap, retries and cancelled runtime. Exclude initial queue time. Explain idle gaps between retries.
- FR-3 Distinguish skipped, cancelled, missing and incomplete jobs. Label partial totals and withhold a passing comparison for incomplete data. Compare complete results with draft 5 elapsed and 10 runner-minutes or ready 12 and 30.
- NFR-1 Bound requests and runtime. Use public Actions metadata and existing GitHub CLI access only. No job logs, spend, external telemetry or credential output.
- C-1 Preserve the workflows, quality gates, repository settings and public build. Document caching and artifact retention. This is a local reporting tool.

## Success criteria

- SC-1 Two simultaneous five-minute jobs report five elapsed and ten runner-minutes. Retry, cancellation, skip and missing-data controls prevent undercounting.
- SC-2 Reproduce one real draft and ready pair from job timestamps. Show scope, seconds, comparison and run references. A result within the time target says nothing about code quality.

## Review boundaries

Reject mixed-stage run pairs even on the same SHA. Check stage evidence and flag ambiguity. A missing Security workflow, unknown job coverage or truncated request yields a partial report. Bound attempts, pages and timeouts. Do not assume the same job list across revisions.
