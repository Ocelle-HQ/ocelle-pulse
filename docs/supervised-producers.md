# Connect a supervised project to a trusted producer

A trusted Java integration running inside the [Quarkus host](quarkus.md) can publish hook events to the same project that the supervisor reads. A standalone launch still starts with collection off. This adapter adds no listener or automatic workstation discovery. The integration owns the private receiver, verifies its peer and decides which launches to admit. Keep hooks, webviews and untrusted code outside this process.

## Admit one launch

Use a project identifier of 32 lowercase hexadecimal characters for ingestion. Keep a separate opaque ID for each provider and source in the same format. The existing read-only probe and shorter project names do not enable ingestion. Inject the CDI singleton `dev.ocelle.pulse.runtime.SupervisedProducers` into the trusted integration. Only this integration should open a launch or hold a read grant.

For example, given the injected bean `host`, a current private `grant`, a trusted `scope` of type `LocalObservations.Scope` and an already verified projected `frame`, the first delivery can use the following Java code.

```java
var expiry = Instant.now().plusSeconds(60);
try (var launch = host.connect(SupervisedProducers.Provider.CODEX, scope, expiry)) {
    var position = host.position(grant);
    var eventId = UUID.randomUUID().toString().replace("-", "");
    var stamp = new HookBridge.Stamp(launch.incarnation(), eventId, 1, Instant.now().toEpochMilli());
    var result = launch.submit(position, stamp, frame);
    // Handle the result before the next delivery. Keep this handle for this launch only.
}
```

- Choose `CLAUDE`, `CODEX` or `GEMINI` from trusted launch configuration. Supply the configured project, provider ID and source ID. Never derive them or the stamp from incoming hook text.
- Accept one projected event name, tab and 32-character pseudonym per frame. Strip only the framing newline. Never submit the original hook payload. See [Claude Code](claude.md), [Codex](codex.md) and [Gemini](gemini.md) for private Unix socket requirements, projection commands and limitations.
- Keep a fresh event ID and increasing sequence per delivery. Retry a conflict only within the same project generation, with the original stamp and a refreshed position. See [observation outcomes](observations.md). A new grant may be necessary to read a position after rotation. Never put grants or frames in logs.
- Bind for at most 120 seconds. Closing the handle revokes that launch independently of read grants. Close on disconnect, stop the receiver and discard queued records. Expiry and shutdown also prevent further writes. A new connection gets a fresh incarnation, including a resumed conversation. Never relabel an old frame with a new stamp.
- Disconnect alone provides no terminal evidence. Prior facts age to unknown after 30 seconds. Supply `launch.observe(position, stamp, sessionId, fact)` only for independent, trusted measurements of heartbeat, assignment or pending interaction. Use a new stamp for each fact. A completed turn cannot establish that an idle session is unassigned and clear.

## Resolve explicit work links

Build [Spec Kitty evidence](kitty-claims.md) or [Spec Kit evidence](spec-kit-links.md) for the exact provider ID, session pseudonym, project and launch incarnation. Call `host.claim(grant, work, report)` or `host.task(grant, task, input)` inside the trusted process. Both queries require the current read grant and use the same project projection. A result neither changes assignment nor writes to either workflow. Treat stale, ambiguous or missing evidence as unconfirmed.

## Verification and rollback

Run `./gradlew :pulse-quarkus:test --tests '*ProducerTest' --tests '*SupervisedOfficeTest'` on Linux with JDK 25. Synthetic frames cover the three mappings, explicit workflow links, duplicate and late events, expiry, revocation and reconnection. The ten-session check observes six busy, ten busy, then six busy again. Four sessions are available again before one loses fresh liveness.

Separate Linux x64 probes used Claude Code 2.1.358, Codex CLI 0.180.0 and Gemini CLI 0.74.1 in disposable profiles. The CLIs contacted a simulated loopback model and sent projected frames to a disposable Unix socket. A separate local harness replayed the initial projected frames through the Java producer bridge into disposable SQLite stores. It committed four Claude events, three Codex events and four Gemini events. None made a session available without assignment and interaction evidence. Live inference and a complete Studio integration remain unverified.

To stop collecting, close each handle, stop the owned receivers and remove opt-in hook settings. Keep the existing read-only host running or follow its shutdown instructions. SQLite retention and the separate local preview are unchanged.
