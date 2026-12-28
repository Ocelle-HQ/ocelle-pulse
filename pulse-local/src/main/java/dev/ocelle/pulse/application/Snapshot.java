// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.application;

import dev.ocelle.pulse.domain.Session;
import dev.ocelle.pulse.domain.Session.Key;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** A single immutable publication. Availability is derived solely from these sessions. */
public record Snapshot(Position position, Map<Key, Session> sessions) {
    public record Position(String project, UUID generation, long revision) {
        public Position {
            if (project.isBlank() || generation == null || revision < 0) {
                throw new IllegalArgumentException("Invalid snapshot position");
            }
        }

        public Position next() {
            return new Position(project, generation, Math.incrementExact(revision));
        }
    }

    public Snapshot {
        Objects.requireNonNull(position);
        sessions = Map.copyOf(sessions);
        if (sessions.keySet().stream().anyMatch(key -> !key.project().equals(position.project()))) {
            throw new IllegalArgumentException("Session outside snapshot project");
        }
    }

    public long availableCount() {
        return sessions.values().stream().filter(Session::available).count();
    }
}
