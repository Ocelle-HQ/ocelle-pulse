// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.ingest;

import dev.ocelle.pulse.application.PresenceCommands;
import dev.ocelle.pulse.application.Snapshot.Position;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.ConcurrentModificationException;
import java.util.Objects;

/** An opt-in host creates one binding per producer. No transport or discovery runs here. */
public final class LocalObservations {
    public enum Result { UNAUTHORIZED, REJECTED, CONFLICT, UNCHANGED, COMMITTED }

    public record Scope(String project, String provider, String source) {
        public Scope {
            ObservationJson.identifier(project);
            ObservationJson.identifier(provider);
            ObservationJson.identifier(source);
        }
    }

    /** Authority is possession of this exact object. It has no wire representation. */
    public static final class Permit {
        private Permit() {}
    }

    public record Binding(LocalObservations endpoint, Permit permit) {}

    private final PresenceCommands commands;
    private final Clock clock;
    private final Scope scope;
    private final Instant expiresAt;
    private final Permit permit = new Permit();

    private LocalObservations(PresenceCommands commands, Clock clock, Scope scope, Instant expiresAt) {
        this.commands = Objects.requireNonNull(commands);
        this.clock = Objects.requireNonNull(clock);
        this.scope = Objects.requireNonNull(scope);
        this.expiresAt = Objects.requireNonNull(expiresAt);
    }

    public static Binding open(PresenceCommands commands, Clock clock, Scope scope, Instant expiresAt) {
        var endpoint = new LocalObservations(commands, clock, scope, expiresAt);
        return new Binding(endpoint, endpoint.permit);
    }

    public Result submit(Permit presented, Position expected, byte[] payload) {
        var now = clock.instant();
        if (presented != permit || !now.isBefore(expiresAt)) {
            return Result.UNAUTHORIZED;
        }
        if (expected == null || !scope.project().equals(expected.project())) {
            return Result.REJECTED;
        }
        try {
            var input = ObservationJson.decode(payload, scope, now);
            var position = commands.observe(expected, input.key(), input.observation(), now);
            return expected.equals(position) ? Result.UNCHANGED : Result.COMMITTED;
        } catch (ConcurrentModificationException conflict) {
            return Result.CONFLICT;
        } catch (IOException | IllegalArgumentException invalid) {
            // Parser errors can contain input fragments. Never propagate or log them.
            return Result.REJECTED;
        }
    }
}
