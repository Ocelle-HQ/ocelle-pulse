// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.domain;

import dev.ocelle.pulse.domain.Session.Key;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Single-writer domain model. Supply a nondecreasing evaluation time, including on reads. */
public final class Sessions {
    private final Duration replayWindow;
    private Instant startFloor = Instant.MIN;
    private final Map<Key, Map<String, SourceEvidence>> evidence = new HashMap<>();
    private final Map<Key, Observation> closed = new HashMap<>();

    public Sessions(Duration replayWindow) {
        if (replayWindow.isNegative()) {
            throw new IllegalArgumentException("Negative replay window");
        }
        this.replayWindow = replayWindow;
    }

    /** A replay identity or the winning evidence for one independently ordered fact. */
    public record Entry(Key key, Observation event, boolean replay, Instant earliest, Instant latest, boolean conflict) {
        static Entry single(Key key, Observation event, boolean replay) {
            return new Entry(key, event, replay, event.expiresAt(), event.expiresAt(), false);
        }
    }

    public record Checkpoint(List<Entry> entries, Instant startFloor) {
        public Checkpoint {
            entries = List.copyOf(entries);
            Objects.requireNonNull(startFloor);
        }
    }

    /** Retain the latest evidence through its deadline plus the supported replay horizon. */
    public Checkpoint checkpoint(Instant now) {
        List<Entry> entries = new ArrayList<>();
        closed.forEach((key, event) -> entries.add(Entry.single(key, event, false)));
        evidence.forEach((key, sources) -> sources.values().forEach(source -> source.collect(key, entries)));
        entries.removeIf(entry -> Duration.between(entry.replay() ? entry.event().observedAt() : entry.latest(), now)
                .compareTo(replayWindow) > 0);
        boolean purgedEnd = closed.values().stream()
                .anyMatch(event -> Duration.between(event.expiresAt(), now).compareTo(replayWindow) > 0);
        return new Checkpoint(entries, purgedEnd ? now : startFloor);
    }

    /** Restore the watermarks directly so tied evidence never depends on row order. */
    public static Sessions restore(Duration replayWindow, Checkpoint checkpoint) {
        var result = new Sessions(replayWindow);
        result.startFloor = checkpoint.startFloor();
        for (var entry : checkpoint.entries()) {
            var event = entry.event();
            if (event.signal() == Observation.Signal.END) {
                result.closed.put(entry.key(), event);
            } else {
                result.evidence.computeIfAbsent(entry.key(), ignored -> new HashMap<>())
                        .computeIfAbsent(event.source(), ignored -> new SourceEvidence(event.sequence().isPresent()))
                        .restore(entry);
            }
        }
        return result;
    }

    /** Fork working state for an isolated transition. Only immutable keys and values are shared. */
    public Sessions copy() {
        var candidate = new Sessions(replayWindow);
        candidate.startFloor = startFloor;
        candidate.closed.putAll(closed);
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
        closed.keySet().forEach(key -> result.put(key, snapshot(key, now)));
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
        if (closed.containsKey(key) || missingStart(key, event, now)) {
            return false;
        }
        var sources = evidence.computeIfAbsent(key, ignored -> new HashMap<>());
        var source = sources.computeIfAbsent(event.source(), ignored -> new SourceEvidence(event.sequence().isPresent()));
        if (!source.accept(event, now, replayWindow)) {
            return false;
        }
        if (event.signal() == Observation.Signal.END) {
            evidence.remove(key);
            closed.put(key, event);
        }
        return true;
    }

    // After tombstone removal, unknown incarnations must establish a fresh start.
    // Ends still win out of order. An observation cannot re-open a purged key by itself.
    private boolean missingStart(Key key, Observation event, Instant now) {
        if (startFloor.equals(Instant.MIN) || evidence.containsKey(key) || event.signal() == Observation.Signal.END) {
            return false;
        }
        return event.signal() != Observation.Signal.START || event.observedAt().isBefore(startFloor)
                || !now.isBefore(event.expiresAt());
    }

    public Session snapshot(Key key, Instant now) {
        var sources = evidence.getOrDefault(key, Map.of()).values();
        if (closed.containsKey(key)) {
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
