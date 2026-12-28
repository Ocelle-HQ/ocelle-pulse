// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.gemini;

import dev.ocelle.pulse.application.Snapshot.Position;
import dev.ocelle.pulse.domain.Observation.Signal;
import dev.ocelle.pulse.ingest.HookBridge;
import dev.ocelle.pulse.ingest.LocalObservations.Result;
import java.util.Map;

/** Events verified on the command-line surface only. */
public record GeminiHooks(HookBridge bridge) {
    private static final Map<String, Signal> EVENTS = Map.of(
            "SessionStart", Signal.START,
            "BeforeAgent", Signal.BUSY,
            "AfterAgent", Signal.IDLE,
            "SessionEnd", Signal.END);

    public Result submit(Position expected, HookBridge.Stamp stamp, String line) {
        return bridge.accept(expected, stamp, line, EVENTS);
    }
}
