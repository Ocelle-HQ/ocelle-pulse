# Rehearse a verifiable offline JVM distribution

[Pulse #15](https://github.com/Ocelle-HQ/ocelle-pulse/issues/15) builds on the [atomic store](atomic-store.md). Follow the [Pulse charter](../../.kittify/charter/charter.md).

## Requirements

- FR-01 Provide a bounded Java 25 process with a loopback snapshot, private host handoff and explicit opt-in collection. Document supported platform, lifetime, shutdown, removal and data handling.
- FR-02 Produce a deterministic versioned archive, dependency inventory, license notices, checksum and source provenance. Separate non-publishing rehearsal from a reviewed tag. Never grant publishing credentials to branches.
- FR-03 Check the exact archive against a trusted digest and expected source revision. Demonstrate offline startup and recovery using disposable state.
- NFR-01 Keep domain code independent of infrastructure. Use synthetic metadata, deterministic time and the existing coverage and quality gates. Exclude hosted services and workflow ownership changes.

## Success criteria

- SC-01 Run two builds and compare results. A changed artifact and incorrect provenance must fail verification.
- SC-02 Read an empty authenticated snapshot offline, exercise upgrade and rollback, and document human-controlled release and verification steps. Actual release publication requires explicit authorization.
