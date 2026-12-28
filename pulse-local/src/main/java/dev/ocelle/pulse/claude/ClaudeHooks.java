// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.claude;

import dev.ocelle.pulse.application.Snapshot.Position;
import dev.ocelle.pulse.domain.Observation.Signal;
import dev.ocelle.pulse.ingest.HookBridge;
import dev.ocelle.pulse.ingest.LocalObservations.Result;
import java.util.Map;
import java.util.Objects;

/** Claude Code 2.1.358. Only the redacted records produced by claude_hook.py belong here. */
public final class ClaudeHooks {
    private static final Map<String, Signal> SIGNALS = Map.of(
            "SessionStart", Signal.START,
            "UserPromptSubmit", Signal.BUSY,
            "Stop", Signal.IDLE,
            "SessionEnd", Signal.END,
            "SubagentStart", Signal.START,
            "SubagentStop", Signal.END);

    private final HookBridge bridge;

    public ClaudeHooks(HookBridge bridge) {
        this.bridge = Objects.requireNonNull(bridge);
    }

    public Result submit(Position expected, HookBridge.Stamp stamp, String line) {
        return bridge.accept(expected, stamp, line, SIGNALS);
    }
}
