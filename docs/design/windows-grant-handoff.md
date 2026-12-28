# Start and stop a supervised Windows memory host

[Pulse #67](https://github.com/Ocelle-HQ/ocelle-pulse/issues/67) covers the private runtime directory and desktop shutdown. Windows QA at 24e57a9 reached the POSIX permission read and exited before listener readiness. The no-settings probe did not exercise this path.

## Requirements

- FR-01 Create a fresh private runtime under a canonical NTFS parent. Reject unsuitable access control, ambiguous paths and missing identity. Verify inherited protection before writing a grant.
- FR-02 Publish complete grants by atomic replacement and revoke the previous grant. Preserve foreign replacements on failure and shutdown. A sharing conflict must never cause an in-place write.
- FR-03 Allow a trusted desktop parent to request an orderly exit without a console, network control route or producer input. Leave the no-settings probe unchanged.
- NFR-01 Keep the existing Linux modes, rotation interval and expiry. Treat the runtime parent and its ancestors as controlled by the trusted supervisor.

## Success criteria

- SC-01 Start memory mode under a private path with spaces. Hold a reader with read, write and delete sharing open until rotation completes. Authenticate with the new grant and reject the old one before closing the original handle.
- SC-02 Reject unsuitable parents and aliases. Replace a handoff entry and verify cleanup preserves the replacement.
- SC-03 Remove the private keep.running marker, wait for the supervised process to stop and check cleanup. Verify the loopback API and grant rotation on the same packaged candidate in [#70](https://github.com/Ocelle-HQ/ocelle-pulse/issues/70).
