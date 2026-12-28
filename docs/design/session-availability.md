# Track session liveness independently of activity and assignment

[Pulse #3](https://github.com/Ocelle-HQ/ocelle-pulse/issues/3) states “Two terminals using one agent profile must remain distinguishable.” A person checking availability needs an accurate count even if an agent goes silent, remains assigned between turns or waits for permission.

## Requirements

- FR-01 Identify one session by project, provider, stable session ID and incarnation. Count each key once. Profiles and work links play no part in identity.
- FR-02 Expose liveness, activity, assignment and outstanding interaction separately. Start and heartbeat give live evidence only. Idle leaves assignment intact. Only live, idle, explicitly unassigned and explicitly clear sessions with fresh evidence count.
- FR-03 At or after each deadline the corresponding evidence becomes unknown even in silence. Only fresh runtime evidence restores liveness. A valid end permanently terminates that incarnation, even when delivered late.
- FR-04 Deduplicate scoped observation identities. Order updates per source and dimension by monotonic sequence where provided, otherwise by observation time. Resolve contradictory ties to unknown. Ignore stale nonterminal updates. Reject observations outside the supported replay window.
- NFR-01 Use deterministic time, reproducible replay tests and opaque identifiers. Retain no transcript or work content.
- C-01 Follow the [charter](../../.kittify/charter/charter.md). Change only the domain and its tests. Exclude storage, listeners, contract changes and workflow writes.

## Success criteria

- SC-01 Two fresh idle sessions sharing a profile count as two. A duplicate start leaves the count unchanged. A blocked or assigned session contributes zero.
- SC-02 Verify availability one nanosecond before the deadline and exclusion at the deadline. The test must detect moving that boundary by one tick.
- SC-03 Seeded permutations including duplicates, tied observations, a late end and a delayed heartbeat converge on the same visible facts. A different incarnation can start independently.

## Review boundaries

Test non-terminal permutations separately so termination cannot hide ordering failures. Reject conflicting reuse of the same event identity instead of overwriting evidence. Include the replay horizon's lower boundary, reject one tick older, and verify a fresh heartbeat cannot refresh stale assignment.

## Tie handling

When reports tie, use the earliest deadline for evidence that enables availability and the latest deadline for blocking or contradictory evidence. Reserve an event ID only after accepting the observation. A rejected event cannot change deduplication state.
