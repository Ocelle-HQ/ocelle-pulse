# Select local presence storage for one authorized project

[Pulse #37](https://github.com/Ocelle-HQ/ocelle-pulse/issues/37) requires “one explicit choice of store before admitting observations.” Keep [#5](https://github.com/Ocelle-HQ/ocelle-pulse/issues/5) and the existing JVM quickstart compatible.

## Requirements

- FR-01 Return a closeable PresenceStore for memory or SQLite. Bind the project at open and reject use after close. Closing twice is safe.
- FR-02 Validate configuration, prepare storage and reconcile on startup. Reject failed opens without path-bearing errors or fallback. Require a private local directory for persistence.
- FR-03 Explain storage choice, replay window, restart and backup. Exclude HTTP, schema changes, distribution and framework dependencies.
- NFR-01 Keep domain and contracts unchanged. Exercise deterministic expiry and project isolation with the existing conformance suite intact.

## Success criteria

- SC-01 SQLite resumes the previous position on reopen, reevaluates deadlines and allows recovery from an offline copy. Memory starts empty.
- SC-02 A broken file or invalid selection fails at startup. Neither a retained port nor an unrelated project can bypass the handle boundary.
