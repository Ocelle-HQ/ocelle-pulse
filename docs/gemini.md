# Observe Gemini CLI turns

A trusted host can opt into Gemini CLI **0.74.1** activity on Linux x64. The host must provide a private Unix stream receiver. A hook alone does not run a Pulse service.

| Native hook | Signal | Scope of evidence |
| --- | --- | --- |
| SessionStart | START | New live incarnation |
| BeforeAgent | BUSY | A turn began |
| AfterAgent | IDLE | The turn ended |
| SessionEnd | END | The headless process reported session termination |

The same conversation UUID returned on resume after SessionEnd. Use a new incarnation for that launch. The tested hooks establish no distinction between waiting for permission and other pauses. No child session or interactive mode is supported by this adapter. No hook supplies assignment, permission clearance or a periodic heartbeat. Turn completion alone never establishes availability. A lost event can leave evidence unknown.

## Install for one launch

Use Python 3.10+ and a trusted, fixed checkout. Run `python3 -IB tools/gemini/observe.py --settings` to print the hook entries. In an isolated launch profile, merge only those entries into `$HOME/.gemini/settings.json` and keep any pre-existing hooks. Review the generated command before trusting it. Use the provider's normal trust controls. Never enable hooks from an untrusted workspace.

Follow the [host receiver protocol](claude.md#host-integration) and [local producer binding](observations.md). Give the child process an absolute `PULSE_HOOK_SOCKET` in a host-owned private directory. Use a dedicated authenticated channel for this project, launch and provider. Verify the peer and restrict access to trusted processes. Socket possession alone is insufficient in a shared account. Keep the ingestion permit in the host.

Read one bounded ASCII line per connection with a timeout. Reject extra records and lengths over 98 bytes including LF. Remove only the final LF. A line contains the exact event name, a tab and a 32-character lowercase hexadecimal pseudonym. The shared hook runner derives this handle from the provider and native session UUID. The handle can correlate repeated launches. Keep it private and do not treat it as a grant.

Construct `new GeminiHooks(new HookBridge(binding, scope))` using `dev.ocelle.pulse.gemini.GeminiHooks` and `dev.ocelle.pulse.ingest.HookBridge`. The host supplies a fresh incarnation per launch, unique event IDs, increasing sequence and receipt time. Call `hooks.submit(position, stamp, line)`. Reuse the same stamp when retrying the same delivery against a newer position within the same generation. Hook records themselves carry no retry identity.

To disable, omit the socket variable, retire the binding and discard the temporary launch profile. This leaves user settings intact. A missing socket or an input over 64 KiB drops the observation silently. The runner bounds socket operations to 200 ms. Do not retain native JSON, prompts, transcript paths or tool arguments.

## Probe and replay

The released `@google/gemini-cli@0.74.1` binary ran in a disposable home on Linux with synthetic input and a loopback model fixture. The CLI and hooks were real. The model responses were simulated. Commands exercised were `gemini -p and gemini -p with --resume latest`.

The initial and resumed invocations produced the table's events in order, all on the same pseudonym. Both exited 0. Another invocation with the receiver offline exited 0. A separate control returned exit 1 from each hook and the CLI still completed. Removing the temporary hooks produced no callbacks. The [synthetic replay](../contracts/fixtures/gemini/turn.tsv) preserves order and substitutes a stable fixture identity.

Run `python3 -B -m unittest discover -s tools/gemini` for the process and socket checks and `./gradlew :pulse-local:test --tests '*GeminiHooksTest'` for projection and retry behavior. Neither test requires model access.
