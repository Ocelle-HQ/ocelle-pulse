# Link a Spec Kit task to a session

A checked task records completion. It cannot identify a worker or close a session. Pulse reports the checkbox and the strength of the link separately. This read-only Java query never claims a task, edits a file or updates an assignment.

## Supported input

The tested release is [Spec Kit v1.5.1](https://github.com/github/spec-kit/releases/tag/v1.5.1). To reproduce the probe, install `specify-cli==1.5.1` from PyPI in a scratch directory, then run `specify init sample --non-interactive --integration codex --ignore-agent-tools --script py`. From the fresh sample, use the installed distribution's `specify_cli/core_pack/scripts/python` helpers.

| Probe | Observed result |
| --- | --- |
| `create_new_feature.py --json --short-name pulse-demo "Demonstrate pulse task links"` | Created `specs/001-pulse-demo/spec.md`. The `feature_directory` field of `.specify/feature.json` selected `specs/001-pulse-demo`. |
| `setup_plan.py --json` | Selected the same directory and created the plan. |
| `setup_tasks.py --json` | Returned FEATURE_DIR and TASKS_TEMPLATE_CONTENT. The command leaves task authoring to the agent. |

The [released template](https://github.com/github/spec-kit/blob/v1.5.1/templates/tasks-template.md) shows task numbers, optional parallel markers and story labels. The installed template had SHA-256 `b0f527d41e546af0c31903e04f9b20965b6b497b573792198f663a64ce128863`. In the generated feature, keep the row prefixes for T001, T003 and T010, replace descriptions with synthetic text and write `tasks.md`. The probe file matched [the public fixture](../contracts/fixtures/speckit/generated.md) byte for byte, SHA-256 `9327236f26e5f844def0715aab8e66159154b3e715202eaa7eb7c11d964ba987`. Sorted file hashes under `.specify` and `specs` were unchanged after the comparison.

Only the trusted host discovers features. Use an explicitly authorised workspace and validate the selected feature directory against its registered root before reading `tasks.md`. Reject traversal, symlinks and unregistered locations. Bind each verified directory to its own opaque feature ID within the project. The current feature pointer cannot enumerate all features. Never execute scripts or follow links from a workspace. The release probe is separate from application code. Pulse needs neither CLI at runtime.

## Query

Call `SpecKitLinks.open(project, expiresAt, clock, presenceQueries, source)` in the trusted host. Keep the resulting permit in process. Call `binding.query().resolve(binding.permit(), task)`. A task combines a project ID, feature ID and task number. Use 32 lowercase hexadecimal characters for each opaque ID, including provider, session and incarnation. Never derive them by encoding descriptions or paths.

The host source supplies an `Input` containing the independently verified task reference, capture instant, version `1.5.1`, bounded file bytes and current explicit evidence. A launcher or operator must identify the exact task and session incarnation. Drop released links immediately. Never infer one from a profile, active terminal, task description or checkbox. Only the matching project can read the result. The host checks authorisation before lookup, after reading the file and before returning.

Bound reads to 128 KiB of UTF-8. Use top-level lines like `- [ ] T001 Description`, `- [x] T003 [P] Description` or `- [X] T010 [P] [US1] Description`. Numbers have exactly three digits. Only the number and checkbox survive parsing. The reader ignores ordinary headings and prose. It declines files with HTML comments, code fences, indented checkbox rows or malformed dash-bracket rows, including unfilled TXXX examples. Supply the authored task list, not the unedited template.

| Status | Meaning |
| --- | --- |
| CONFIRMED | Exactly one currently evidenced incarnation is live in the project snapshot. Only this status returns its key. |
| UNRESOLVED | No matching evidence, missing task, unsupported version, unavailable source or invalid input. |
| AMBIGUOUS | Repeated task number in this feature or multiple distinct current candidates. |
| STALE | Future or expired evidence, outdated source capture or a missing, expired or ended session. |

A capture or link is fresh for less than 30 seconds from observation. An earlier explicit evidence deadline takes precedence. Expired evidence cannot confirm a session. Removing one link never cancels another.

Run `./gradlew :pulse-local:test --tests '*SpecKitLinksTest'` to exercise the generated shape and [other feature, duplicate and malformed inputs](../contracts/fixtures/speckit/), permission expiry, session isolation and unchanged snapshots.
