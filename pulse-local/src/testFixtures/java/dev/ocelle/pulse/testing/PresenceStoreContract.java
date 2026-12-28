// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.testing;

import static org.junit.jupiter.api.Assertions.*;

import dev.ocelle.pulse.application.Presence;
import dev.ocelle.pulse.application.PresenceStore;
import dev.ocelle.pulse.application.Snapshot;
import dev.ocelle.pulse.domain.Observation;
import dev.ocelle.pulse.domain.Observation.Signal;
import dev.ocelle.pulse.domain.Session.Key;
import dev.ocelle.pulse.domain.Session.Liveness;
import dev.ocelle.pulse.domain.Sessions;
import java.time.Instant;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.OptionalLong;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

/** Extend this fixture with a fresh adapter per call, using a replay window of at least one minute. */
public abstract class PresenceStoreContract {
    private static final String PROJECT = "demo";
    private static final Key FIRST = new Key(PROJECT, "runtime", "one", "a");
    private static final Key SECOND = new Key(PROJECT, "runtime", "two", "a");
    private static final Instant NOW = Instant.EPOCH;
    private static final Instant LIMIT = NOW.plusSeconds(10);

    protected abstract PresenceStore newStore();

    private static Observation event(Signal signal) {
        return new Observation("source", signal.name(), OptionalLong.empty(), NOW, LIMIT, signal);
    }

    private static Snapshot start(Presence presence) {
        var empty = presence.snapshot(PROJECT, NOW);
        assertEquals(0, empty.position().revision());
        assertTrue(empty.sessions().isEmpty());
        var receipt = presence.observe(empty.position(), FIRST, event(Signal.START), NOW);
        var snapshot = presence.snapshot(PROJECT, NOW);
        assertEquals(receipt, snapshot.position());
        return snapshot;
    }

    @Test
    void competingWriterReceivesConflictBeforeClockValidation() {
        var presence = new Presence(newStore());
        var initial = presence.snapshot(PROJECT, NOW).position();
        var later = NOW.plusSeconds(1);
        var start = event(Signal.START);
        var winner = presence.observe(initial, FIRST, start, later);
        assertThrows(ConcurrentModificationException.class, () -> presence.observe(initial, SECOND, start, NOW));
        assertThrows(IllegalArgumentException.class, () -> presence.observe(winner, SECOND, start, NOW));
        assertEquals(winner, presence.snapshot(PROJECT, later).position());
    }

    @Test
    public void duplicateDoesNotAdvanceRevision() {
        var presence = new Presence(newStore());
        var first = start(presence);
        assertEquals(1, first.position().revision());
        var duplicate = presence.observe(first.position(), FIRST, event(Signal.START), NOW);
        assertEquals(first.position(), duplicate);
        assertEquals(first, presence.snapshot(PROJECT, NOW));
    }

    @Test
    void nullTimeDoesNotPoisonFirstRead() {
        var presence = new Presence(newStore());
        assertThrows(NullPointerException.class, () -> presence.snapshot(PROJECT, null));
        assertEquals(0, presence.snapshot(PROJECT, NOW).position().revision());
    }

    @Test
    void duplicateAtExpiryReturnsOnlyAPositionAndTheNextReadReconcilesOnce() {
        var presence = new Presence(newStore());
        var current = start(presence).position();
        for (Signal signal : List.of(Signal.IDLE, Signal.CLEAR, Signal.UNASSIGNED)) {
            current = presence.observe(current, FIRST, event(signal), NOW);
        }
        assertEquals(1, presence.snapshot(PROJECT, NOW).availableCount());
        var receipt = presence.observe(current, FIRST, event(Signal.START), LIMIT);
        assertEquals(current, receipt);
        var expired = presence.snapshot(PROJECT, LIMIT);
        assertEquals(current.next(), expired.position());
        assertEquals(0, expired.availableCount());
        assertEquals(expired, presence.snapshot(PROJECT, LIMIT));
    }

    @Test
    void failedOrRejectedChangesCannotReserveAnId() {
        var store = newStore();
        var presence = new Presence(store);
        var first = start(presence);
        var idle = event(Signal.IDLE);
        var initial = first.position();
        Predicate<Sessions> failBeforePublication = candidate -> {
            assertTrue(candidate.observe(FIRST, idle, NOW));
            throw new IllegalStateException("before publication");
        };
        assertThrows(IllegalStateException.class, () -> store.commit(initial, NOW, failBeforePublication));
        assertEquals(first, presence.snapshot(PROJECT, NOW));
        assertEquals(first, store.commit(first.position(), NOW, candidate -> {
            assertTrue(candidate.observe(FIRST, idle, NOW));
            return false;
        }));
        var position = presence.observe(first.position(), FIRST, idle, NOW);
        var saved = presence.snapshot(PROJECT, NOW);
        assertEquals(position, saved.position());
        assertEquals(2, saved.position().revision());
        var conflicting = new Observation("source", Signal.IDLE.name(), OptionalLong.empty(), NOW, LIMIT, Signal.END);
        assertThrows(IllegalArgumentException.class, () -> presence.observe(position, FIRST, conflicting, NOW));
        assertEquals(saved, presence.snapshot(PROJECT, NOW));
    }

    @Test
    void projectionAndCommittedStateAreDetached() {
        var store = newStore();
        var presence = new Presence(store);
        var first = start(presence);
        var escaped = new AtomicReference<Sessions>();
        var next = store.commit(first.position(), NOW, candidate -> {
            escaped.set(candidate);
            return candidate.observe(SECOND, event(Signal.START), NOW);
        });
        escaped.get().observe(FIRST, event(Signal.END), NOW);
        assertEquals(next, presence.snapshot(PROJECT, NOW));
        assertEquals(1, first.sessions().size());
        assertEquals(2, next.sessions().size());
        var frozen = next.sessions();
        assertThrows(UnsupportedOperationException.class, frozen::clear);
        var receipt = presence.observe(next.position(), FIRST, event(Signal.END), NOW);
        var ended = presence.snapshot(PROJECT, NOW);
        assertEquals(receipt, ended.position());
        assertEquals(Liveness.ENDED, ended.sessions().get(FIRST).liveness());
        assertEquals(3, ended.position().revision());
    }

    @Test
    void twoWritersCannotPublishAtOnePosition() throws Exception {
        var presence = new Presence(newStore());
        var initial = presence.snapshot(PROJECT, NOW).position();
        for (Signal signal : List.of(Signal.IDLE, Signal.UNASSIGNED, Signal.CLEAR)) {
            for (Key key : List.of(FIRST, SECOND)) {
                initial = presence.observe(initial, key, event(signal), NOW);
            }
        }
        var expected = initial;
        var barrier = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var results = List.of(FIRST, SECOND).stream().map(key -> pool.submit(() -> {
                barrier.await(5, TimeUnit.SECONDS);
                try {
                    return presence.observe(expected, key, event(Signal.START), NOW);
                } catch (ConcurrentModificationException conflict) {
                    return null;
                }
            })).toList();
            var left = results.getFirst().get(6, TimeUnit.SECONDS);
            var right = results.getLast().get(6, TimeUnit.SECONDS);
            assertNotEquals(left == null, right == null);
            var winner = presence.snapshot(PROJECT, NOW);
            assertEquals(left == null ? right : left, winner.position());
            assertEquals(expected.revision() + 1, winner.position().revision());
            assertEquals(1, winner.availableCount());
            var loser = left == null ? FIRST : SECOND;
            assertFalse(winner.sessions().get(loser).available());
            var receipt = presence.observe(winner.position(), loser, event(Signal.START), NOW);
            var both = presence.snapshot(PROJECT, NOW);
            assertEquals(2, both.availableCount());
            assertEquals(receipt, both.position());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void renewalAndExpiryAreRevisionedEvenWhenTheCountStaysZero() {
        var presence = new Presence(newStore());
        var first = start(presence);
        var time = LIMIT.minusNanos(1);
        var deadline = LIMIT.plusSeconds(1);
        var beat = new Observation("source", "beat", OptionalLong.empty(), time, deadline, Signal.HEARTBEAT);
        var renewed = presence.observe(first.position(), FIRST, beat, time);
        assertEquals(2, renewed.revision());
        assertEquals(renewed, presence.expire(PROJECT, LIMIT).position());
        assertThrows(IllegalArgumentException.class, () -> presence.snapshot(PROJECT, time));
        var expired = presence.snapshot(PROJECT, deadline);
        assertEquals(3, expired.position().revision());
        assertEquals(Liveness.UNKNOWN, expired.sessions().get(FIRST).liveness());
        assertEquals(0, expired.availableCount());
        assertEquals(expired, presence.snapshot(PROJECT, deadline));
    }

    @Test
    void acceptedEventsAndRevisionsStayWithinTheirProject() {
        var presence = new Presence(newStore());
        var first = start(presence);
        var other = new Key("other", "runtime", "one", "a");
        var otherPosition = presence.snapshot(other.project(), NOW).position();
        var receipt = presence.observe(otherPosition, other, event(Signal.START), NOW);
        var second = presence.snapshot(other.project(), NOW);
        assertEquals(receipt, second.position());
        assertEquals(1, second.position().revision());
        assertEquals(1, second.sessions().size());
        assertTrue(second.sessions().containsKey(other));
        assertEquals(first, presence.snapshot(PROJECT, NOW));
    }

    @Test
    void rejectsAnotherProjectOrStoreGeneration() {
        var store = newStore();
        var presence = new Presence(store);
        var position = presence.snapshot(PROJECT, NOW).position();
        var other = new Key("other", "runtime", "one", "a");
        var start = event(Signal.START);
        assertThrows(IllegalArgumentException.class, () -> presence.observe(position, other, start, NOW));
        Predicate<Sessions> crossProject = state -> state.observe(other, start, NOW);
        assertThrows(IllegalArgumentException.class, () -> store.commit(position, NOW, crossProject));
        assertTrue(presence.snapshot("other", NOW).sessions().isEmpty());
        var replacement = new Presence(newStore());
        assertNotEquals(position.generation(), replacement.snapshot(PROJECT, NOW).position().generation());
        assertThrows(ConcurrentModificationException.class, () -> replacement.observe(position, FIRST, start, NOW));
        assertEquals(0, replacement.snapshot(PROJECT, NOW).position().revision());
    }
}
