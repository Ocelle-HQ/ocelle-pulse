# Observe Claude Code locally

A native host can follow a Claude Code turn without storing its prompt or opening a transcript. The opt-in adapter covers Claude Code **2.1.358** on Linux x64 in noninteractive mode. The verified signals are deliberately narrow.

| Hook | Session | Pulse observation |
| --- | --- | --- |
| SessionStart | Parent | START establishes liveness |
| UserPromptSubmit | Parent | BUSY |
| Stop | Parent | IDLE ends a turn and leaves the session open |
| SessionEnd | Parent | END closes the incarnation |
| SubagentStart | Child | START |
| SubagentStop | Child | END |

No hook here proves work ownership, permission status, periodic liveness or available capacity. Keep missing facts unknown. A long turn can outlast the 30-second liveness evidence. Resume, interactive mode and other releases remain unverified. Tool hooks are ignored.

## Host integration

A host supplies the receiver. The repository provides the [hook](../tools/claude/claude_hook.py) and the Java mapping. There is no background daemon or automatic discovery.

1. Opt in one trusted project and launch. Create a private directory accessible only to the host account and a dedicated Unix stream socket inside it. Accept only the intended local producer. Never expose a network listener or choose the scope from the input. The socket assumes trusted same-account code.
2. Open a [local observation binding](observations.md) for a host-selected project, Claude provider and source with a short permit lifetime. Keep the permit and application ports in the host. Construct `new ClaudeHooks(new HookBridge(binding, scope))` using `dev.ocelle.pulse.claude.ClaudeHooks` and `dev.ocelle.pulse.ingest.HookBridge`.
3. Accept at most one ASCII record per connection with a bounded read deadline and a maximum of 98 bytes including the final LF. Close after reading. Reject malformed or extra data. Strip only the final LF. Each record contains the hook name, one tab and a 32-character lowercase hexadecimal handle.
4. Assign a fresh opaque incarnation for each runtime launch. Give each accepted delivery its own opaque event ID, a nonnegative increasing sequence for the source and a trusted receipt time in Unix milliseconds. Call `hooks.submit(position, new HookBridge.Stamp(incarnation, eventId, sequence, observedAt), line)`. Use the host's current project position. For a conflict within the same generation, retry the same record with the **same stamp** and a refreshed position. The hook protocol does not identify independent redeliveries. Never replay a previous launch after a reset.

The hook reads at most 65,537 bytes to reject input over 64 KiB. It parses the native envelope transiently and forwards only recognised events and pseudonyms. Parent identity uses the Claude session UUID. Children require both that UUID and an agent ID. A handle is the first 128 bits of SHA-256 over a compact JSON array of provider and identity parts. The host scope and incarnation complete the key. Handles are linkable pseudonyms. Never send raw hook input, filesystem paths, credentials or diagnostic output to Pulse.

## Enable and remove

Use Python 3.10+ and a trusted checkout. After starting the host receiver, run from the checkout root in a POSIX shell. Set `socket_path` to the absolute path provided by the host. This example starts a normal CLI invocation and can use your configured model.

```sh
overlay=$(python3 -IB tools/claude/claude_hook.py --settings)
PULSE_HOOK_SOCKET="$socket_path" claude --settings "$overlay" -p 'Respond with OK'
```

The overlay applies to this invocation only. Omit both the environment assignment and the overlay to disable it. Close the receiver and retire the binding. No user settings file needs editing. Stop issuing permits and let existing ones expire. The hook is silent with no receiver, malformed input or socket failure. Socket operations have a 200 ms timeout and the overlay gives each command two seconds. A dropped hook yields no observation.

## Reproduction evidence

The released Linux x64 binary from `@anthropic-ai/claude-code@2.1.358` reported version 2.1.358. Its SHA-256 was `b4867406bbf4053e627d466a46dde08b509962e4f0cd240deefc08ed440617d5`. The probe used a disposable home, synthetic session UUID, isolated settings, `-p --no-session-persistence` and a loopback-only fake Messages endpoint. No live model or user credentials were required.

- The single-turn run emitted SessionStart, UserPromptSubmit, Stop and SessionEnd for one identity. The CLI exited 0.
- The Agent run used three synthetic responses. The [redacted real hook records](../contracts/fixtures/claude/cli-2.1.358.tsv) show one parent and a distinct child sharing the same native session. Both child callbacks carried the same agent ID. The CLI exited 0.
- With the receiver absent the CLI exited 0. Removing the overlay produced zero hook records and the CLI exited 0. Separate probes returned status 1 from every hook command and both runs still completed.

Run `python3 -B -m unittest discover -s tools/claude` to check the socket boundary against [synthetic records](../contracts/fixtures/claude/lifecycle.tsv). Run `./gradlew :pulse-local:test --tests '*ClaudeHooksTest' --tests '*HookBridgeTest'` to replay the real and synthetic records through the in-memory store. The tests need no Claude installation or inference.
