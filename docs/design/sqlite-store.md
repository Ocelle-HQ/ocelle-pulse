# Recover local presence after a restart

[Pulse #5](https://github.com/Ocelle-HQ/ocelle-pulse/issues/5) builds on the [atomic store](atomic-store.md). Follow the [Pulse charter](../../.kittify/charter/charter.md).

## Requirements

- FR-01 Persist isolated project checkpoints, store generation, revision, accepted IDs and ordering evidence in a real SQLite transaction. Keep database dependencies in the adapter.
- FR-02 Reconcile evidence against the current time before publishing a recovered view. Never infer availability from stale evidence. Preserve terminal state and reject duplicate replay.
- FR-03 Support fresh creation and a versioned schema upgrade. Document backup, rollback and recovery with a fail-closed response to unknown or invalid schemas.
- NFR-01 Keep domain code independent of infrastructure. Use synthetic metadata, deterministic time and the existing coverage and quality gates. Exclude hosted services and workflow ownership changes.

## Success criteria

- SC-01 Run the shared store suite on disk, exercise competing writers and verify committed state across a separate JVM restart.
- SC-02 Interrupt publication and migration independently. Verify rollback and retry, then record the engine version and dependency checksums.
