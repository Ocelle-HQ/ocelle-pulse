# Reconnect to scoped presence changes

[Pulse #7](https://github.com/Ocelle-HQ/ocelle-pulse/issues/7) builds on the [atomic store](atomic-store.md). Follow the [Pulse charter](../../.kittify/charter/charter.md).

## Requirements

- FR-01 Authenticate every loopback event request with the snapshot grant. Bind the cursor to scope, store generation and revision.
- FR-02 Publish versioned revision invalidations only. Duplicate delivery must be safe. Require a fresh snapshot on gaps, invalid cursors or store replacement.
- FR-03 Bound delivery per reader. Transport keepalives must never extend evidence or grants. Document reconnection and retry timing.
- NFR-01 Keep domain code independent of infrastructure. Use synthetic metadata, deterministic time and the existing coverage and quality gates. Exclude hosted services and workflow ownership changes.

## Success criteria

- SC-01 Exercise a real listener across disconnect and two updates. Validate duplicate handling, recovery and agreement with an authorized snapshot.
- SC-02 Reject wrong scopes and expired access and test slow readers. Publish redacted examples and check compatibility.
