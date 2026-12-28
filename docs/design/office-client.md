# Follow ten sessions from a local example client

[Pulse #14](https://github.com/Ocelle-HQ/ocelle-pulse/issues/14) builds on the [atomic store](atomic-store.md). Follow the [Pulse charter](../../.kittify/charter/charter.md).

## Requirements

- FR-01 Use synthetic events with the real local snapshot and event listener. Distinguish idle, busy, pending, ended and unknown evidence without inferring capacity.
- FR-02 Show read-only confirmed work links through the authorized host APIs for both supported frameworks.
- FR-03 Handle a missed event or expired cursor with a full refresh. Exclude stale sessions. Never duplicate a session on reconnect.
- NFR-01 Keep domain code independent of infrastructure. Use synthetic metadata, deterministic time and the existing coverage and quality gates. Exclude hosted services and workflow ownership changes.

## Success criteria

- SC-01 Demonstrate six occupied sessions and four available, ten occupied on dispatch and six occupied again on release.
- SC-02 Expire an observation during a disconnect and converge after recovery. Run from a public checkout with neither workflow CLI installed.
