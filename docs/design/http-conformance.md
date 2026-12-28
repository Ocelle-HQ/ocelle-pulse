# Verify HTTP runtime compatibility

[Pulse #38](https://github.com/Ocelle-HQ/ocelle-pulse/issues/38) asks for "a reusable black-box v2 suite accepting a host fixture". The JDK host at f8b7c10 is the first target. The contract is contracts/openapi/v2/presence.yaml plus docs/live-updates.md.

## Requirements

- FR-01 Read a fresh snapshot from an authenticated loopback listener. Exercise one bounded SSE response, a gap beyond the two-revision window, replacement snapshot and current comment.
- FR-02 Verify rejected and expired grants, v1 exclusion and no-store policy. Reject an incompatible payload with a safe diagnostic.
- FR-03 Run identical assertions through an interchangeable fixture. Document how another host supplies state and access.
- NFR-01 Keep production sources, domain dependencies and contract unchanged. Use synthetic metadata, fixed time, controlled revision changes and bounded requests. Exclude real tokens and response bodies from diagnostics.

## Success criteria

- SC-01 The real JDK listener passes and a deliberately broken response fails the suite without echoing sensitive payloads.
- SC-02 Existing tests remain intact and ./gradlew check passes before landing.
