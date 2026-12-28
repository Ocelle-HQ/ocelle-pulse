// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** One source uses a single ordering mode, with an independent watermark for each fact. */
final class SourceEvidence {
    private final boolean sequenced;
    private final Map<String, Observation> seen = new HashMap<>();
    private final Map<Class<?>, Reading> facts = new HashMap<>();

    SourceEvidence(boolean sequenced) {
        this.sequenced = sequenced;
    }

    void collect(Session.Key key, List<Sessions.Entry> entries) {
        seen.values().forEach(event -> entries.add(Sessions.Entry.single(key, event, true)));
        facts.values().forEach(reading -> entries.add(new Sessions.Entry(key, reading.event(), false,
                reading.earliest(), reading.latest(), reading.conflict())));
    }

    void restore(Sessions.Entry entry) {
        var event = entry.event();
        if (entry.replay()) {
            seen.put(event.eventId(), event);
        } else {
            facts.put(event.signal().fact.getDeclaringClass(),
                    new Reading(event, entry.earliest(), entry.latest(), entry.conflict()));
        }
    }

    SourceEvidence copy() {
        var candidate = new SourceEvidence(sequenced);
        candidate.seen.putAll(seen);
        candidate.facts.putAll(facts);
        return candidate;
    }

    // A tie cannot extend availability or clear a blocker while any tied evidence is fresh.
    record Reading(Observation event, Instant earliest, Instant latest, boolean conflict) {
        Reading(Observation event) {
            this(event, event.expiresAt(), event.expiresAt(), false);
        }

        Instant deadline() {
            return switch (event.signal()) {
                case BUSY, ASSIGNED, PENDING, END -> latest;
                case START, HEARTBEAT, IDLE, UNASSIGNED, CLEAR -> conflict ? latest : earliest;
            };
        }

        Reading tie(Observation other) {
            return new Reading(event,
                    earliest.isBefore(other.expiresAt()) ? earliest : other.expiresAt(),
                    latest.isAfter(other.expiresAt()) ? latest : other.expiresAt(),
                    conflict || event.signal().fact != other.signal().fact);
        }
    }

    Reading latest(Class<?> dimension) {
        return facts.get(dimension);
    }

    boolean accept(Observation event, Instant now, Duration replayWindow) {
        if (sequenced != event.sequence().isPresent()) {
            throw new IllegalArgumentException("Source changed its ordering mode");
        }
        var duplicate = seen.get(event.eventId());
        if (duplicate != null && Duration.between(duplicate.observedAt(), now).compareTo(replayWindow) <= 0) {
            if (!duplicate.equals(event)) {
                throw new IllegalArgumentException("Conflicting observation identity");
            }
            return false;
        }
        var dimension = event.signal().fact.getDeclaringClass();
        var previous = latest(dimension);
        int order = previous == null ? 1 : event.orderAgainst(previous.event());
        if (order < 0 && event.signal() != Observation.Signal.END) {
            return false;
        }
        seen.values().removeIf(item -> Duration.between(item.observedAt(), now).compareTo(replayWindow) > 0);
        seen.put(event.eventId(), event);
        facts.put(dimension, order == 0 ? previous.tie(event) : new Reading(event));
        return true;
    }
}
