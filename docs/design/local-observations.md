# Accept only scoped runtime observations

[Pulse #8](https://github.com/Ocelle-HQ/ocelle-pulse/issues/8) builds on the [atomic store](atomic-store.md). Follow the [Pulse charter](../../.kittify/charter/charter.md).

## Requirements

- FR-01 Bind an expiring local producer capability to its issuing boundary, project, provider and source. Reject unauthorized or mismatched calls before executing commands.
- FR-02 Publish a versioned, bounded UTF-8 JSON schema with explicit fields and opaque identifiers. Reject oversized input, unknown fields, duplicates, malformed values and unsupported versions without retaining payloads.
- FR-03 Derive expiry from trusted policy and apply changes through PresenceCommands. Distinguish stale positions from unchanged and committed observations. Document retry behavior.
- NFR-01 Keep domain code independent of infrastructure. Use synthetic metadata, deterministic time and the existing coverage and quality gates. Exclude hosted services and workflow ownership changes.

## Success criteria

- SC-01 Exercise actual boundary fixtures with synthetic data. A retry of one accepted event advances the project revision only once.
- SC-02 Verify unauthorized and invalid inputs leave state unchanged. Inspect committed records, results and diagnostics for private markers and check integration with durable storage as it becomes available.
