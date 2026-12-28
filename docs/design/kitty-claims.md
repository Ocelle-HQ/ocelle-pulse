# Resolve current Spec Kitty work claims

[Pulse #12](https://github.com/Ocelle-HQ/ocelle-pulse/issues/12) builds on the [atomic store](atomic-store.md). Follow the [Pulse charter](../../.kittify/charter/charter.md).

## Requirements

- FR-01 Read supported Spec Kitty 3.2.7 JSON status without mutating mission state. Record command, supported version, limitations and synthetic fixtures.
- FR-02 Scope claims to an authorized project, mission and work package. Require explicit evidence for one current session incarnation. Separate ambiguous and historical claims.
- FR-03 Expose current associations to an authorized host query. Release removes only the matching claim. Stopped turns never change lanes.
- NFR-01 Keep domain code independent of infrastructure. Use synthetic metadata, deterministic time and the existing coverage and quality gates. Exclude hosted services and workflow ownership changes.

## Success criteria

- SC-01 Distinguish two missions using WP01. Test releases, simultaneous sessions under one profile, historical implementers and missing sessions.
- SC-02 Compare fixtures with the pinned CLI. Verify unchanged source state, missing fields and unsupported versions.
