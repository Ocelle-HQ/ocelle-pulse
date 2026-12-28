# Commit presence changes and counts together

[Pulse #4](https://github.com/Ocelle-HQ/ocelle-pulse/issues/4) describes the risk. “A reader can otherwise observe a session change before its corresponding count is updated.” A project reader needs one consistent view while collectors retry, race or stop reporting.

## Requirements

- FR-01 Separate observation and expiry commands from the snapshot query. Publish a project, store generation, revision, immutable session map and available count from one committed state. A new memory store starts empty at revision zero with a fresh generation.
- FR-02 Compare the expected project, generation and revision atomically. Commit accepted evidence, including ordering and deduplication data, the projection and the next revision together. Stale writers must see a conflict. Duplicates, rejected updates and failed commits leave all committed state unchanged.
- FR-03 Use explicit time and the [#3 session rules](https://github.com/Ocelle-HQ/ocelle-pulse/issues/3). Reconcile overdue expiry before returning a snapshot. Recheck renewed evidence before publishing an expiry. A stale timer or repeated read cannot advance the revision when the visible facts stay unchanged.
- FR-04 Provide a public in-memory adapter and reusable conformance checks for future adapters. Never expose mutable working state to readers or permit writes to leak between projects.
- NFR-01 Keep domain and application dependencies inward and demonstrate the architecture rule with a failing control. Use synthetic metadata and deterministic tests with bounded waits.
- C-01 Follow the [charter](../../.kittify/charter/charter.md). This delivery covers Java ports, handlers, isolation of the existing domain state, the memory adapter and tests. Exclude network listeners, scheduler services, SQLite, distributed storage, event sourcing, publishing and workflow changes.

## Success criteria

- SC-01 Two writers race at one expected revision. Exactly one commits and the winner's session, count and revision agree in a fresh read. Retry the loser against the new revision without losing data.
- SC-02 Verify that duplicate, stale and invalid writes and an exception before publication preserve the snapshot and metadata. The same conformance check must fail on an adapter that changes revision after rejection.
- SC-03 Show that expiry in silence changes the snapshot exactly once, a renewed session survives the previous deadline, and a previous store generation cannot authorize a write to a fresh store.
- SC-04 Run the conformance checks from a clean checkout and confirm the domain has no dependencies on adapters or transport.
