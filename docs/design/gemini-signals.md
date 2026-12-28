# Map Gemini CLI 0.74.1 lifecycle observations

[Pulse #11](https://github.com/Ocelle-HQ/ocelle-pulse/issues/11) builds on the [atomic store](atomic-store.md). Follow the [Pulse charter](../../.kittify/charter/charter.md).

## Requirements

- FR-01 Probe Gemini CLI 0.74.1 in an isolated opt-in configuration with synthetic inputs. Record version, verified hooks, identity scope and missing evidence.
- FR-02 Map only verified lifecycle events to the existing observation boundary. Reject ambiguous identities. Separate resumed sessions, turn activity and termination and never infer work ownership or permissions.
- FR-03 Document reversible setup, safe failure and privacy. Keep prompts, paths, transcripts and credentials out of storage and diagnostics.
- NFR-01 Keep domain code independent of infrastructure. Use synthetic metadata, deterministic time and the existing coverage and quality gates. Exclude hosted services and workflow ownership changes.

## Success criteria

- SC-01 Compare a redacted real CLI session with synthetic replay and prove a distinct activity transition under one scoped identity.
- SC-02 Test unsupported signals and collector failure. Remove temporary configuration and confirm normal host operation.
