# Rehearse a Linux x64 executable for Studio

[Pulse #44](https://github.com/Ocelle-HQ/ocelle-pulse/issues/44) checks whether Studio can run the packaged service without a separate Java installation.

## Requirements

- FR-01 Pin GraalVM, verify its digest and inventory the executable, source revision, native libraries and SQLite loading requirements.
- FR-02 Exercise the shared offline workload without a JVM. Check grant rotation, scoped ingestion, state after restart and explicit failure on unavailable SQLite support.
- FR-03 Reject changed artifacts and compare size, startup and peak memory with the same JVM revision. Document rollback and tested platform constraints.
- NFR-01 Keep native compilation manual and bounded outside the default PR jobs.

## Success criteria

- SC-01 An offline Linux x64 host without Java completes the same authenticated office rehearsal as the JVM.
- SC-02 A broken binary or native dependency stops the rehearsal. Storage selection stays explicit.
