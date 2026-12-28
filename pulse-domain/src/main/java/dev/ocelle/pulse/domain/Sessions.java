// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.domain;

import dev.ocelle.pulse.domain.Session.Key;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Single-writer domain model. Supply a nondecreasing evaluation time, including on reads. */
public final class Sessions {
    private final Duration replayWindow;
    private final Map<Key, Map<String, SourceEvidence>> evidence = new HashMap<>();
    private final Set<Key> closed = new HashSet<>();

    public Sessions(Duration replayWindow) {
        if (replayWindow.isNegative()) {
            throw new IllegalArgumentException("Negative replay window");
        }
        this.replayWindow = replayWindow;
    }

    /** Fork working state for an isolated transition. Only immutable keys and values are shared. */
    public Sessions copy() {
        var candidate = new Sessions(replayWindow);
        candidate.closed.addAll(closed);
        evidence.forEach((key, sources) -> {
            Map<String, SourceEvidence> detached = new HashMap<>();
            sources.forEach((source, value) -> detached.put(source, value.copy()));
            candidate.evidence.put(key, detached);
        });
        return candidate;
    }

    /** Include ended incarnations for clients that need to distinguish expiry from termination. */
    public Map<Key, Session> snapshot(Instant now) {
        Map<Key, Session> result = new HashMap<>();
        evidence.keySet().forEach(key -> result.put(key, snapshot(key, now)));
        closed.forEach(key -> result.put(key, snapshot(key, now)));
        return Map.copyOf(result);
    }

    /**
     * Only accepted observations reserve their scoped event ID during the replay window,
     * even after newer evidence supersedes them. A conflicting reuse throws.
     * Duplicates, stale input and updates after termination return false without reserving IDs.
     */
    public boolean observe(Key key, Observation event, Instant now) {
        Objects.requireNonNull(key);
        Duration age = Duration.between(event.observedAt(), now);
        if (age.isNegative() || age.compareTo(replayWindow) > 0) {
            return false;
        }
        if (closed.contains(key)) {
            return false;
        }
        var sources = evidence.computeIfAbsent(key, ignored -> new HashMap<>());
        var source = sources.computeIfAbsent(event.source(), ignored -> new SourceEvidence(event.sequence().isPresent()));
        if (!source.accept(event, now, replayWindow)) {
            return false;
        }
        if (event.signal() == Observation.Signal.END) {
            evidence.remove(key);
            closed.add(key);
        }
        return true;
    }

    public Session snapshot(Key key, Instant now) {
        var sources = evidence.getOrDefault(key, Map.of()).values();
        if (closed.contains(key)) {
            return new Session(Session.Liveness.ENDED, Session.Activity.UNKNOWN,
                    Session.Assignment.UNKNOWN, Session.Interaction.UNKNOWN);
        }
        return new Session(consensus(sources, now, Session.Liveness.UNKNOWN),
                consensus(sources, now, Session.Activity.UNKNOWN),
                consensus(sources, now, Session.Assignment.UNKNOWN),
                consensus(sources, now, Session.Interaction.UNKNOWN));
    }

    private static <T extends Enum<T>> T consensus(Iterable<SourceEvidence> sources, Instant now, T unknown) {
        T result = unknown;
        var dimension = unknown.getDeclaringClass();
        for (var source : sources) {
            var reading = source.latest(dimension);
            if (reading == null || now.compareTo(reading.deadline()) >= 0) {
                continue;
            }
            var value = dimension.cast(reading.event().signal().fact);
            if (reading.conflict() || (result != unknown && result != value)) {
                return unknown;
            }
            result = value;
        }
        return result;
    }

    public long availableCount(String project, Instant now) {
        return evidence.keySet().stream()
                .filter(key -> key.project().equals(project))
                .filter(key -> snapshot(key, now).available())
                .count();
    }
}
