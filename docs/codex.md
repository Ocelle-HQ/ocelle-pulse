# Observe Codex CLI turns

A trusted host can opt into Codex CLI **0.180.0** activity on Linux x64. The host must provide a private Unix stream receiver. A hook alone does not run a Pulse service.

| Native hook | Signal | Scope of evidence |
| --- | --- | --- |
| SessionStart | START | Fresh liveness for this launch |
| UserPromptSubmit | BUSY | A turn began |
| Stop | IDLE | The turn ended. The session remains open |

The probe registered SubagentStart and SubagentStop as well. This exec fixture did not advertise a spawn tool or produce a verified child identity. The adapter rejects explicit child markers. Use only a host-controlled, single-agent exec session. The probe did not establish support for child runs, interactive mode, editors, desktop sessions or session termination. Without further evidence, liveness expires to unknown. No hook supplies assignment, permission clearance or a periodic heartbeat. Turn completion alone never establishes availability. A lost event can leave evidence unknown.

## Install for one launch

Use Python 3.10+ and a trusted, fixed checkout. Run `python3 -IB tools/codex/observe.py --settings` to print the hook entries. In an isolated launch profile, merge only those entries into `$CODEX_HOME/hooks.json` and keep any pre-existing hooks. Review the generated command before trusting it. Use the provider's normal trust controls. Never enable hooks from an untrusted workspace.

Follow the [host receiver protocol](claude.md#host-integration) and [local producer binding](observations.md). Give the child process an absolute `PULSE_HOOK_SOCKET` in a host-owned private directory. Use a dedicated authenticated channel for this project, launch and provider. Verify the peer and restrict access to trusted processes. Socket possession alone is insufficient in a shared account. Keep the ingestion permit in the host.

Read one bounded ASCII line per connection with a timeout. Reject extra records and lengths over 98 bytes including LF. Remove only the final LF. A line contains the exact event name, a tab and a 32-character lowercase hexadecimal pseudonym. The shared hook runner derives this handle from the provider and native session UUID. The handle can correlate repeated launches. Keep it private and do not treat it as a grant.

Construct `new CodexHooks(new HookBridge(binding, scope))` using `dev.ocelle.pulse.codex.CodexHooks` and `dev.ocelle.pulse.ingest.HookBridge`. The host supplies a fresh incarnation per launch, unique event IDs, increasing sequence and receipt time. Call `hooks.submit(position, stamp, line)`. Reuse the same stamp when retrying the same delivery against a newer position within the same generation. Hook records themselves carry no retry identity.

To disable, omit the socket variable, retire the binding and discard the temporary launch profile. This leaves user settings intact. A missing socket or an input over 64 KiB drops the observation silently. The runner bounds socket operations to 200 ms. Do not retain native JSON, prompts, transcript paths or tool arguments.

## Probe and replay

The released `@openai/codex@0.180.0` binary ran in a disposable home on Linux with synthetic input and a loopback model fixture. The CLI and hooks were real. The model responses were simulated. Commands exercised were `codex exec and codex exec resume --last`.

The initial and resumed invocations produced the table's events in order, all on the same pseudonym. Both exited 0. Another invocation with the receiver offline exited 0. A separate control returned exit 1 from each hook and the CLI still completed. Removing the temporary hooks produced no callbacks. The [synthetic replay](../contracts/fixtures/codex/turn.tsv) preserves order and substitutes a stable fixture identity.

Run `python3 -B -m unittest discover -s tools/codex` for the process and socket checks and `./gradlew :pulse-local:test --tests '*CodexHooksTest'` for projection and retry behavior. Neither test requires model access.
