# Connect opt-in producers to a supervised project

[Pulse #41](https://github.com/Ocelle-HQ/ocelle-pulse/issues/41) lets a trusted native host populate the supervised projection with scoped lifecycle metadata.

## Requirements

- FR-01 Route opt-in Claude Code, Codex and Gemini lifecycle observations through existing validation ports into the same selected project store used for reads. Require independent producer authority with bounded lifetime and revocation.
- FR-02 Connect explicit Spec Kitty and Spec Kit work associations without changing authoritative status. An idle turn alone never proves availability or completes work.
- FR-03 Reject unauthorised, replayed, foreign-project or prohibited inputs before storage. On disconnect revoke the binding and reject late events from it. Close all owned resources on shutdown.
- NFR-01 No transcript access, automatic process discovery or developer profile mutation. Keep the supervised host empty until opt-in. Preserve existing adapter behavior for other clients.

## Success criteria

- SC-01 Synthetic provider events reach the query projection. Reproduce the 6 → 10 → 6 busy office scenario, then expire a session and check the remaining available count.
- SC-02 Prove scoped rejection, reconnect and duplicate handling with disposable provider fixtures. Check logs and storage for excluded markers and distinguish simulated responses from actual provider inference.
