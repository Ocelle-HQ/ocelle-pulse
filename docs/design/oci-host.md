# Run Pulse in a private container namespace

[Pulse #45](https://github.com/Ocelle-HQ/ocelle-pulse/issues/45) gives a standalone operator a local container option without public ingress.

## Requirements

- FR-01 Verify the JVM candidate and base digest. Run as a non-root user on a read-only filesystem with private runtime storage and optional SQLite data volume.
- FR-02 Run the shared HTTP checks from the same namespace. Verify restart recovery, health, old grant rejection, SIGTERM and cleanup.
- FR-03 Demonstrate external isolation and refusal of unsafe storage permissions. Inspect inventory, history and notices, and rehearse digest-based rollback.
- NFR-01 Keep builds opt-in, bounded and local. Do not publish images, map public ports or require registry credentials.

## Success criteria

- SC-01 The colocated client reads authenticated state across restart while external access fails.
- SC-02 The image contains no runtime data. An invalid volume fails startup. A previous local image can be selected by digest.
