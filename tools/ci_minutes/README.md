# Measure Pulse CI time

Use this report to see how much runner time parallel checks used while you waited for a PR. It reads public GitHub Actions metadata on demand. It never schedules a workflow.

From the repository root, use Python 3.10+ and a GitHub CLI already signed in to github.com. Pick the **Pulse CI** and **Security** run IDs for one PR event from [Actions](https://github.com/Ocelle-HQ/ocelle-pulse/actions). The IDs appear after `/runs/` in each URL. Supply the stage at the time of the run. A single commit may have both a draft and ready event.

```sh
python3 tools/ci_minutes/report.py draft 52214114669 52214114716
python3 tools/ci_minutes/report.py ready 52219238871 52219238859
```

These [PR #1](https://github.com/Ocelle-HQ/ocelle-pulse/pull/1) samples were recorded on 28 December 2026. Times are UTC. Each run had one attempt.

| Stage and head | Pulse CI | Security | Elapsed | Runner time |
| --- | --- | --- | --- | --- |
| Draft `54b34ce` | [03:04:42–03:05:22](https://github.com/Ocelle-HQ/ocelle-pulse/actions/runs/52214114669) | [Two skips](https://github.com/Ocelle-HQ/ocelle-pulse/actions/runs/52214114716) | 40 s | 40 s (0.667 min) |
| Ready `5c7eb30` | [03:45:54–03:47:06](https://github.com/Ocelle-HQ/ocelle-pulse/actions/runs/52219238871) | [03:45:55–03:47:21](https://github.com/Ocelle-HQ/ocelle-pulse/actions/runs/52219238859) | 87 s | 72 + 86 = 158 s (2.633 min) |

## Read the JSON

- Each attempt has a UTC window, elapsed seconds, runner seconds and minutes, and counts of skipped and cancelled jobs. Across the selected runs, elapsed time spans the first executing job's start to the last finish. This excludes initial queue time and includes idle gaps before retries. Runner time adds every measured interval, including overlap, retries and cancelled runtime. Skips consume zero. These figures measure execution time only and cannot establish billing or release readiness.
- `within` and `over` compare exact seconds with the [charter](../../.kittify/charter/charter.md) targets. Drafts allow 5 elapsed and 10 runner-minutes. Ready PRs allow 12 and 30. Both results exit 0.
- `incomplete` exits 1. Treat all times as known subtotals. Check `issues` at both report and attempt level. If a conversion to draft triggered only Pulse CI, omit the Security ID to see the partial measurement.
- Conflicting stage, PR, revision or workflow evidence exits 2. For example, `draft 52214114669 52217438292` mixes two stages of the same commit.

## Coverage and limits

The tool checks the promotion step in verify and whether codeql ran. Missing stage evidence or different run creation timestamps leave the pair unconfirmed. Select matching runs carefully. GitHub does not provide a shared event identifier here.

The report checks first-attempt job names against each revision's workflow file. It supports Pulse's simple final `jobs` block with two-space indentation and literal job IDs. Matrix jobs, custom job names and reusable workflows require a coverage review before using the report. Later attempts may rerun a subset. Missing IDs, invalid durations and truncated job lists prevent a complete comparison.

At most 14 GET requests read two run records, two workflow definitions and a single page of up to 100 jobs for each of five attempts per run. Each call has a ten-second timeout within a shared 45-second budget. Missing history, API failures or exceeded limits produce incomplete data. No job logs, artifacts or billing endpoints are read.

Pulse CI reads the Gradle cache on pull requests and permits cache writes on main. Failed test reports have three-day artifact retention. This local tool creates no cache or artifacts.

Run the offline regression suite with `python3 -B -m unittest discover -s tools/ci_minutes`.
