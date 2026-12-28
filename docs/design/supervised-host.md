# Supervise a single local project across credential rotations

[Pulse #39](https://github.com/Ocelle-HQ/ocelle-pulse/issues/39) extends the isolated Quarkus host. The original JDK launcher retains its time limit. Preserve [local project storage](../sqlite.md) and the [charter](../../.kittify/charter/charter.md).

## Requirements

- FR-01 Compose one project and one explicit memory or SQLite store through CDI. Initialize storage before readiness. Reconcile expiry on reads without losing state at a refresh.
- FR-02 Hand the trusted native host a short-lived read grant through a private local file. Replace it atomically, maintain at most one valid grant per host, and reject expired, superseded or previous-process grants. Keep credentials out of command arguments, logs and client-visible state.
- FR-03 On SIGTERM, stop admission, drain accepted reads and close the store. Clean only owned handoff files, including on partial startup. Document restart, access renewal, failure recovery and private directory requirements.
- NFR-01 Retain the no-listener bootstrap and its smoke verification. Defer HTTP transport and external producers. Keep domain and preview contracts unchanged.

## Success criteria

- SC-01 Advance a controlled clock beyond 900 seconds, rotate repeatedly and read the same revision using fresh authority. Reject the old grant including at the expiry boundary.
- SC-02 Verify both modes from an external process. Observe private handoff, restart with fresh authority, graceful stop and safe refusal of invalid settings.
