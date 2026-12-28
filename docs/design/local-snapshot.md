# Read an authorized local presence snapshot

[Pulse #6](https://github.com/Ocelle-HQ/ocelle-pulse/issues/6) builds on the [atomic store](atomic-store.md). Follow the [Pulse charter](../../.kittify/charter/charter.md).

## Requirements

- FR-01 Serve a versioned OpenAPI 3.1 snapshot on IPv4 loopback through PresenceQueries. Preserve the earlier draft and version the incompatible response.
- FR-02 Require an unexpired read grant from the trusted host. Derive project scope from the grant. Reject mismatches and never include credentials, internal keys or session data in errors.
- FR-03 Return only approved metadata, a committed revision and an opaque cursor bound to project, generation and revision. Reconcile expiry on reads.
- NFR-01 Keep domain code independent of infrastructure. Use synthetic metadata, deterministic time and the existing coverage and quality gates. Exclude hosted services and workflow ownership changes.

## Success criteria

- SC-01 Exercise a real ephemeral listener, from empty through populated to expired, including missing credentials and wrong scope.
- SC-02 Validate examples and real responses against the published schema. Confirm an incompatible fixture fails and no listener binds beyond loopback.
