# Read v2 presence through authenticated Quarkus REST

[Pulse #40](https://github.com/Ocelle-HQ/ocelle-pulse/issues/40) lets a native Studio reader move to the supervised host using the [existing v2 contract](../../contracts/openapi/v2/presence.yaml).

## Requirements

- FR-01 Expose the snapshot and finite event response through Quarkus REST with the existing cursor encoding, status codes, no-store headers and gap recovery. Always derive project authority from the supervised host.
- FR-02 Bind only to loopback in an explicit API mode. Reject missing, expired, wrong-project and replaced grants. Check access before returning data. Keep handoff material off URLs, logs and browser contexts. Disable public development, schema and management surfaces.
- FR-03 Use the repository v2 schema as the source for SmallRye OpenAPI. Verify paths, schemas, security and response headers including a failing drift control.
- NFR-01 Keep the preview launcher and no-listener modes operational, preserve test coverage and dependency verification. Keep Quarkus outside the domain.

## Success criteria

- SC-01 The same fixture passes against both implementations with assignment uncertainty, current events, changed revisions, invalid cursors and resnapshot.
- SC-02 A packaged host rejects invalid authority, invalid methods, v1 and development routes. Neither control replies nor process logs expose data. Check actual bind addresses.
