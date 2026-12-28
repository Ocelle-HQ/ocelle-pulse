# Verify the Quarkus JVM service offline

[Pulse #43](https://github.com/Ocelle-HQ/ocelle-pulse/issues/43) lets Studio integrators exercise a packaged local service before choosing a delivery format.

## Requirements

- FR-01 Assemble a versioned JVM bundle twice from clean inputs. Verify its digest against a trusted value and its provenance against the requested revision. Retain dependency inventory and notices.
- FR-02 Drive ten synthetic sessions through scoped producers, authenticated snapshots and reconnect. Verify six busy sessions, then ten, then six. Cross 900 seconds with rotated access. Restart with the same private SQLite store.
- FR-03 Reject modified inputs and old grants. Verify loopback binding, shutdown cleanup, the original preview smoke and rollback using disposable data.
- NFR-01 Keep network access unnecessary at runtime and keep the rehearsal outside default CI. Record startup, memory, execution cost and limitations. Publish no release or tag.

## Success criteria

- SC-01 Rebuilt digests match and the client rejects an incorrect source revision or a damaged archive.
- SC-02 The office workload survives service restart with its stored evidence. A disconnected reader must obtain a fresh grant. Stopping the service removes access.
