// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.ingest;

import dev.ocelle.pulse.application.Snapshot.Position;
import dev.ocelle.pulse.domain.Observation.Signal;
import dev.ocelle.pulse.ingest.LocalObservations.Result;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/** Connect a trusted host's bounded hook records to its existing local producer binding. */
public final class HookBridge {
    /** Assigned by the host at admission. Reuse unchanged on retries of this delivery. */
    public record Stamp(String incarnation, String eventId, long sequence, long observedAt) {}

    private final LocalObservations.Binding binding;
    private final LocalObservations.Scope scope;

    public HookBridge(LocalObservations.Binding binding, LocalObservations.Scope scope) {
        this.binding = Objects.requireNonNull(binding);
        this.scope = Objects.requireNonNull(scope);
    }

    /** One exact event name, a tab and one opaque handle. Remove only the framing newline. */
    public Result accept(Position expected, Stamp stamp, String line, Map<String, Signal> mapping) {
        if (line == null || line.length() > 97) {
            return Result.REJECTED;
        }
        int separator = line.indexOf('\t');
        if (separator <= 0) {
            return Result.REJECTED;
        }
        var signal = mapping.get(line.substring(0, separator));
        if (signal == null) {
            return Result.REJECTED;
        }
        return submit(expected, stamp, line.substring(separator + 1), signal);
    }

    public Result submit(Position expected, Stamp stamp, String sessionId, Signal signal) {
        try {
            // All interpolated identifiers must match the v1 lowercase hexadecimal grammar.
            var envelope = String.format(Locale.ROOT,
                    "{\"version\":1,\"project\":\"%s\",\"provider\":\"%s\",\"source\":\"%s\","
                            + "\"sessionId\":\"%s\",\"incarnation\":\"%s\",\"eventId\":\"%s\","
                            + "\"signal\":\"%s\",\"sequence\":%d,\"observedAt\":%d}",
                    scope.project(), scope.provider(), scope.source(), ObservationJson.identifier(sessionId),
                    ObservationJson.identifier(stamp.incarnation()), ObservationJson.identifier(stamp.eventId()),
                    signal.name(), stamp.sequence(), stamp.observedAt());
            return binding.endpoint().submit(binding.permit(), expected, envelope.getBytes(StandardCharsets.UTF_8));
        } catch (RuntimeException unavailable) {
            // Host and parser exceptions may contain private data. Never forward them to the hook.
            return Result.REJECTED;
        }
    }
}
