// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.memory;

import dev.ocelle.pulse.application.PresenceStore;
import dev.ocelle.pulse.application.Snapshot;
import dev.ocelle.pulse.application.Snapshot.Position;
import dev.ocelle.pulse.domain.Sessions;
import java.time.Duration;
import java.time.Instant;
import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Predicate;

/** In-process reference adapter. Discarding the instance discards all projects and their generation. */
public final class MemoryStore implements PresenceStore {
    private record State(Sessions sessions, Snapshot snapshot, Instant evaluatedAt) {}

    private final UUID generation = UUID.randomUUID();
    private final Sessions empty;
    private final Map<String, State> projects = new HashMap<>();
    private boolean changing;

    public MemoryStore(Duration replayWindow) {
        empty = new Sessions(replayWindow);
    }

    private State current(String project, Instant now) {
        Objects.requireNonNull(now);
        if (changing) {
            throw new IllegalStateException("Nested storage calls are not supported");
        }
        var state = projects.get(project);
        if (state == null) {
            var snapshot = new Snapshot(new Position(project, generation, 0), Map.of());
            return new State(empty, snapshot, now);
        }
        return state;
    }

    private static void validateTime(State state, Instant now) {
        if (now.isBefore(state.evaluatedAt())) {
            throw new IllegalArgumentException("Evaluation time moved backwards");
        }
    }

    @Override
    public synchronized Snapshot commit(Position expected, Instant now, Predicate<Sessions> change) {
        var current = current(expected.project(), now);
        if (!current.snapshot().position().equals(expected)) {
            throw new ConcurrentModificationException("Stale presence position");
        }
        validateTime(current, now);
        var candidate = current.sessions().copy();
        changing = true;
        try {
            if (!change.test(candidate)) {
                return current.snapshot();
            }
        } finally {
            changing = false;
        }
        // The callback may retain its candidate. Never install a reference it has seen.
        var committed = candidate.copy();
        var snapshot = new Snapshot(expected.next(), committed.snapshot(now));
        projects.put(expected.project(), new State(committed, snapshot, now));
        return snapshot;
    }

    @Override
    public synchronized Snapshot reconcile(String project, Instant now) {
        var current = current(project, now);
        validateTime(current, now);
        var snapshot = current.snapshot();
        var visible = current.sessions().snapshot(now);
        if (!visible.equals(snapshot.sessions())) {
            snapshot = new Snapshot(snapshot.position().next(), visible);
        }
        projects.put(project, new State(current.sessions(), snapshot, now));
        return snapshot;
    }
}
