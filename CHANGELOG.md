# Changelog

## Unreleased

- **Maintainers can require fresh, bound Sonar evidence before promotion (#16).** The promotion check fails closed on missing or mismatched evidence and requires the gate conditions with zero new issues; Java analysis resolves types from the classpath the build exports. The [maintainer setup](README.md#maintainer-setup) records the small-diff boundary.

- **Operators can rehearse the Linux-tested ZIP on Windows before release (#70).** The [manual Windows job](docs/release.md#rehearse-on-windows) checks renewal, producer input and SQLite recovery under a standard account. Native results are pending.

- **Windows supervisors can test inherited producer input independently of host startup (#69).** The [input adapter](docs/quarkus-bundle.md#optional-private-producer) now checks the Windows standard handle instead of looking for Linux procfs. Packaged Windows startup remains under verification in #66.

- **Operators can compare the runtime and tools used in native and OCI rehearsals (#60).** Earlier reports left the full harness revision uncertain. The [manual evidence guide](tools/evidence/README.md) records both revisions and checks their input fingerprints.

- **Linux operators can rehearse a supervised JVM upgrade and rollback before release (#15).** The preview tested two copies of one build. The [release workflow](docs/release.md) now checks two versions and requires approval before signing and publishing the tested ZIP.

- **Studio integrators can test the Linux x64 host without installing Java (#44).** The [native rehearsal](docs/native.md) checks an executable and its SQLite library against the same office workload as the JVM bundle.

- **Supervisors can distinguish invalid launch settings from unsupported host operations (#71).** Both previously produced the same error. [Startup diagnostics](docs/quarkus.md#diagnose-supervised-startup) now identify known causes without revealing settings and retain the generic message for unknown failures.

- **Maintainers can use one approval workflow for successive stable releases (#62).** The first workflow pinned v0.1.0. The [release workflow](docs/release.md) now checks the selected tag and builds that version.

- **Studio integrators can rehearse the packaged Quarkus service offline (#43).** The new [JVM rehearsal](docs/quarkus-bundle.md) verifies the archive, drives ten sessions through a private pipe and checks grant renewal and restart. The preview remains available.

- **Standalone operators can test Pulse in a private container namespace (#45).** The [rootless Docker rehearsal](docs/oci.md) checks authenticated loopback access, SQLite recovery and image rollback without publishing a port.

- **Supervisors can check project health and sample session counts privately (#42).** The host opens no additional listener and exports no telemetry by default. See the [health guide](docs/health.md).

- **A trusted Quarkus integration can now connect Claude Code, Codex and Gemini to one supervised project (#41).** Each opt-in launch has revocable access. The supervisor can also resolve explicit Spec Kitty and Spec Kit links without changing work status.

- **Windows desktop supervisors can request a graceful stop without a console (#67).** Previous launches failed the POSIX permission check. The [desktop handoff](docs/quarkus.md#verify-a-windows-desktop-launch) checks NTFS ownership and permissions before writing credentials. Packaged Windows verification remains open in #70.

- **A supervisor can keep one Quarkus project open across read-grant renewals (#39).** The host can select memory or SQLite and revoke access on rotation or shutdown. The separate HTTP preview retains its 15-minute limit.

- **Hosts can select memory or SQLite for one authorized project (store-selection, #37).** The new closeable store checks the selected project at startup and stops on storage errors. The preview launcher keeps its in-memory behavior.

- **Windows supervisors can test a private SQLite store on NTFS (#68).** The [project store](docs/sqlite.md#windows-storage-verification) now checks Windows access rules and holds a writer lock. The old POSIX check prevented opening the database. Packaged Windows verification is pending in #70.

- **Developers can rehearse a local Linux JVM installation (#15).** The offline bundle includes a time-limited loopback launcher, runtime inventory and checksum. Publication remains a separate maintainer action.

- **Hosts can opt in to Claude Code activity updates (#9).** The hook forwards a session pseudonym and a verified event name. A finished turn cannot establish that the agent is free.

- **Local producers can now submit authenticated session observations (#8).** The in-process adapter rejects unrecognized metadata before storage and allows a producer to retry without creating another revision.

- **Hosts can now distinguish current Spec Kitty claims from past implementers (#12).** Only fresh evidence linking a work package to one live session confirms an association.

- **Developers can check a separate Quarkus host (#36).** The new Linux smoke test starts a packaged JVM process, queries an empty project through CDI, checks for network sockets and verifies shutdown. The existing launcher still serves the local API.

- **Studio readers can opt in to authenticated Quarkus snapshots and finite events (#40).** The supervised host previously opened no HTTP listener. Set `PULSE_API=true` with the project settings to serve both v2 routes on loopback.

- **Hosts can opt in to Codex CLI activity updates (#10).** The hook forwards a session pseudonym and a verified event name. A finished turn cannot establish that the agent is free.

- **Pulse now counts only sessions with fresh evidence that they are available (#3).** An idle session can still hold work or wait for permission. Either condition keeps it out of the available count, as does a missing or expired signal.

- **Local presence now survives a restart with SQLite (#5).** Reopening a store keeps the last committed revision and rechecks expiry before reporting availability.

- **Hosts can opt in to Gemini CLI activity updates (#11).** The hook forwards a session pseudonym and a verified event name. A finished turn cannot establish that the agent is free.

- **Readers now get session state and the available count at the same revision (#4).** The in-memory store rejects competing writes at a stale revision and reconciles expiry before returning a snapshot.

- **Local clients can now read presence from an authenticated loopback endpoint (#6).** The v2 snapshot separates unknown assignment from unassigned work and returns a revision and a scoped cursor.

- **Local readers can now detect missed updates after reconnecting (#7).** A scoped event signals a newer revision. Clients refresh their snapshot after a change or an invalid cursor.

- **Hosts can now look up a Spec Kit task by feature and project (#13).** Checkbox state alone cannot establish ownership or change session liveness.

- **The office example now shows ten agents moving between busy and available states (#14).** Run the demo without installing workflow CLIs to see how a reconnect changes the available count.

- **Linux operators can use the same ZIP naming rules for both JVM bundles (#61).** The [preview verifier](docs/distribution.md) previously accepted some alternate spellings. Both verifiers now require unique, canonical relative file names before extraction.
