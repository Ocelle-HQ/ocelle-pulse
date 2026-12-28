# Release the supervised Quarkus service

[Pulse #15](https://github.com/Ocelle-HQ/ocelle-pulse/issues/15) gives Linux users a verified offline JVM installation with a recoverable SQLite store.

## Requirements

- FR-01 Build the first candidate for v0.1.0 (BD-1). Check the tag, source revision, app version, dependency inventory, checksums and provenance. Retain the preview fallback.
- FR-02 Rehearse a distinct earlier candidate, upgrade and rollback on private disposable state. Verify authenticated use beyond 900 seconds offline before promotion.
- FR-03 Allow publication only for the reviewed main revision and one release approval by Ivoos0 or MOES-Media (BD-2). Promote the exact tested bytes and verify a fresh download.
- NFR-01 Keep long checks opt-in. Grant release writes only to the gated job. Never publish during rehearsal or replace existing releases.

## Success criteria

- SC-01 An offline test accepts the matching candidate and rejects changed bytes, source or version. The recovery drill reads persisted sessions after upgrade and rollback.
- SC-02 Workflow controls reject unapproved or mismatched candidates and demonstrate a separate read-only rehearsal path. Live approval and public download evidence remain necessary before closing the issue.
