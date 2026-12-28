// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.domain;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static dev.ocelle.pulse.domain.Observation.Signal.*;
import static org.junit.jupiter.api.Assertions.*;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import dev.ocelle.pulse.domain.Observation.Signal;
import dev.ocelle.pulse.domain.Session.Activity;
import dev.ocelle.pulse.domain.Session.Assignment;
import dev.ocelle.pulse.domain.Session.Interaction;
import dev.ocelle.pulse.domain.Session.Key;
import dev.ocelle.pulse.domain.Session.Liveness;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.OptionalLong;
import java.util.Random;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import org.junit.jupiter.api.Test;

class SessionTest {
    private static final Instant NOW = Instant.EPOCH;
    private static final Instant LIMIT = NOW.plusSeconds(5);
    private static final String PROJECT = "project";
    private static final String PROVIDER = "provider";
    private static final Key FIRST = new Key(PROJECT, PROVIDER, "one", "a");
    private static final Key NEXT = new Key(PROJECT, PROVIDER, "one", "b");
    private static final Duration WINDOW = Duration.ofSeconds(60);
    private static final List<Signal> READY = List.of(START, IDLE, UNASSIGNED, CLEAR);

    private static Observation event(Signal signal) {
        return timed(signal, signal.name(), NOW, LIMIT);
    }

    private static Observation timed(Signal signal, String id, Instant observed, Instant expiry) {
        return new Observation(PROVIDER, id, OptionalLong.empty(), observed, expiry, signal);
    }

    private static Observation ordered(Signal signal, long sequence, Instant time) {
        return new Observation(PROVIDER, signal.name(), OptionalLong.of(sequence), time, LIMIT, signal);
    }

    private static Sessions ready(Key... keys) {
        var sessions = new Sessions(WINDOW);
        for (Key key : keys) {
            READY.forEach(signal -> sessions.observe(key, event(signal), NOW));
        }
        return sessions;
    }

    @Test
    void startAloneCannotEstablishAvailability() {
        var sessions = new Sessions(WINDOW);
        sessions.observe(FIRST, event(START), NOW);
        var snapshot = sessions.snapshot(FIRST, NOW);
        assertEquals(new Session(Liveness.LIVE, Activity.UNKNOWN, Assignment.UNKNOWN, Interaction.UNKNOWN), snapshot);
        assertFalse(snapshot.available());
    }

    @Test
    void countUsesScopedIdentityEvenForOneSharedProfile() {
        var sessions = ready(FIRST, NEXT, new Key(PROJECT, PROVIDER, "two", "a"),
                new Key(PROJECT, "another", "one", "a"), new Key("other", PROVIDER, "one", "a"));
        assertFalse(sessions.observe(FIRST, event(START), NOW));
        assertEquals(4, sessions.availableCount(PROJECT, NOW));
        assertEquals(1, sessions.availableCount("other", NOW));
        sessions.observe(FIRST, event(END), NOW);
        assertEquals(3, sessions.availableCount(PROJECT, NOW));
        assertTrue(sessions.snapshot(NEXT, NOW).available());
    }

    @Test
    void expiryIsExclusive() {
        var sessions = ready(FIRST);
        assertTrue(sessions.snapshot(FIRST, LIMIT.minusNanos(1)).available());
        assertFalse(sessions.snapshot(FIRST, LIMIT).available());
        assertEquals(Liveness.UNKNOWN, sessions.snapshot(FIRST, LIMIT).liveness());
        assertEquals(0, sessions.availableCount(PROJECT, LIMIT));
        assertFalse(new Session(Liveness.LIVE, Activity.IDLE, Assignment.ASSIGNED, Interaction.CLEAR).available());
        assertFalse(new Session(Liveness.LIVE, Activity.IDLE, Assignment.UNASSIGNED, Interaction.PENDING).available());
    }

    @Property
    void onlyUnassignedIdleSessionsCanBeAvailable(@ForAll Activity activity, @ForAll Assignment assignment,
            @ForAll Interaction interaction, @ForAll Liveness liveness) {
        var snapshot = new Session(liveness, activity, assignment, interaction);
        boolean eligible = snapshot.equals(new Session(Liveness.LIVE, Activity.IDLE, Assignment.UNASSIGNED, Interaction.CLEAR));
        assertEquals(eligible, snapshot.available());
    }

    @Property
    void expiredSessionsNeverCount(@ForAll int seconds) {
        assertFalse(ready(FIRST).snapshot(FIRST, LIMIT.plusSeconds(Integer.toUnsignedLong(seconds))).available());
    }

    @Test
    void heartbeatRenewsOnlyRuntimeEvidence() {
        var sessions = ready(FIRST);
        var renewed = LIMIT.plusSeconds(4);
        sessions.observe(FIRST, timed(HEARTBEAT, "beat", LIMIT, renewed), LIMIT);
        assertEquals(new Session(Liveness.LIVE, Activity.UNKNOWN, Assignment.UNKNOWN, Interaction.UNKNOWN),
                sessions.snapshot(FIRST, LIMIT));
        sessions.observe(FIRST, timed(IDLE, "idle2", LIMIT, renewed), LIMIT);
        sessions.observe(FIRST, timed(CLEAR, "clear2", LIMIT, renewed), LIMIT);
        assertFalse(sessions.snapshot(FIRST, LIMIT).available());
        sessions.observe(FIRST, timed(UNASSIGNED, "free2", LIMIT, renewed), LIMIT);
        assertTrue(sessions.snapshot(FIRST, LIMIT).available());
        assertEquals(Liveness.UNKNOWN, sessions.snapshot(FIRST, renewed).liveness());
    }

    @Test
    void clearingPermissionAndFinishingATurnDoNotReleaseWork() {
        var sessions = ready(FIRST);
        var later = NOW.plusSeconds(1);
        sessions.observe(FIRST, timed(PENDING, "permission", later, LIMIT), later);
        assertEquals(0, sessions.availableCount(PROJECT, later));
        sessions.observe(FIRST, timed(ASSIGNED, "claim", later, LIMIT), later);
        sessions.observe(FIRST, timed(BUSY, "work", later, LIMIT), later);
        var finished = later.plusSeconds(1);
        sessions.observe(FIRST, timed(CLEAR, "resolved", finished, LIMIT), finished);
        sessions.observe(FIRST, timed(IDLE, "idle2", finished, LIMIT), finished);
        assertEquals(new Session(Liveness.LIVE, Activity.IDLE, Assignment.ASSIGNED, Interaction.CLEAR),
                sessions.snapshot(FIRST, finished));
        assertEquals(0, sessions.availableCount(PROJECT, finished));
    }

    @Test
    void scopedEventIdentityCannotBeReusedWithDifferentContent() {
        var sessions = ready(FIRST);
        assertThrows(IllegalArgumentException.class,
                () -> sessions.observe(FIRST, timed(BUSY, IDLE.name(), NOW, LIMIT), NOW));
        assertTrue(sessions.snapshot(FIRST, NOW).available());
        var other = new Observation("other", IDLE.name(), OptionalLong.empty(), NOW, LIMIT, BUSY);
        assertTrue(sessions.observe(FIRST, other, NOW));
        assertEquals(Activity.UNKNOWN, sessions.snapshot(FIRST, NOW).activity());
    }

    @Test
    void rejectsFutureAndOldEvidenceIncludingEnds() {
        var sessions = ready(FIRST);
        var oldest = NOW.minus(WINDOW);
        assertFalse(sessions.observe(FIRST, timed(END, "old", oldest.minusNanos(1), LIMIT), NOW));
        assertFalse(sessions.observe(FIRST, timed(END, "future", NOW.plusNanos(1), LIMIT), NOW));
        assertTrue(sessions.snapshot(FIRST, NOW).available());
        assertTrue(sessions.observe(FIRST, timed(END, "limit", oldest, NOW), NOW));
        assertEquals(Liveness.ENDED, sessions.snapshot(FIRST, LIMIT).liveness());
    }

    @Test
    void timeOrderingAndTiesAreLocalToEachDimension() {
        var sessions = ready(FIRST);
        assertFalse(sessions.observe(FIRST, timed(BUSY, "old", NOW.minusSeconds(1), LIMIT), NOW));
        sessions.observe(FIRST, event(BUSY), NOW);
        assertEquals(Activity.UNKNOWN, sessions.snapshot(FIRST, NOW).activity());
        sessions.observe(FIRST, timed(IDLE, "agree", NOW, LIMIT), NOW);
        assertEquals(Activity.UNKNOWN, sessions.snapshot(FIRST, NOW).activity());
        var later = NOW.plusSeconds(1);
        sessions.observe(FIRST, timed(IDLE, "new", later, LIMIT), later);
        assertTrue(sessions.snapshot(FIRST, later).available());
        var mixed = ordered(BUSY, 2, NOW);
        assertThrows(IllegalArgumentException.class, () -> sessions.observe(FIRST, mixed, NOW));
    }

    private static Sessions replay(List<Observation> events, long seed) {
        var shuffled = new ArrayList<>(events);
        Collections.shuffle(shuffled, new Random(seed));
        var sessions = new Sessions(WINDOW);
        shuffled.forEach(event -> sessions.observe(FIRST, event, NOW));
        return sessions;
    }

    @Property(seed = "32703")
    void nonTerminalReplayConverges(@ForAll long seed) {
        var events = List.of(ordered(START, 1, NOW), ordered(START, 1, NOW), ordered(BUSY, 2, NOW),
                ordered(IDLE, 3, NOW.minusNanos(1)), ordered(CLEAR, 4, NOW),
                ordered(ASSIGNED, 5, NOW), ordered(UNASSIGNED, 5, NOW));
        var sessions = replay(events, seed);
        assertEquals(new Session(Liveness.LIVE, Activity.IDLE, Assignment.UNKNOWN, Interaction.CLEAR),
                sessions.snapshot(FIRST, NOW));
    }

    @Property(seed = "32704")
    void validEndAlwaysWins(@ForAll long seed) {
        var events = List.of(event(START), event(START), event(IDLE), event(BUSY),
                timed(END, "end", NOW.minusSeconds(1), LIMIT), event(HEARTBEAT));
        var sessions = replay(events, seed);
        assertFalse(sessions.observe(FIRST, timed(HEARTBEAT, "late", NOW, LIMIT), NOW));
        assertEquals(new Session(Liveness.ENDED, Activity.UNKNOWN, Assignment.UNKNOWN, Interaction.UNKNOWN),
                sessions.snapshot(FIRST, LIMIT));
    }

    @Test
    void equalEvidenceCannotExtendItsOwnDeadline() {
        var sessions = ready(FIRST);
        var extended = LIMIT.plusSeconds(1);
        sessions.observe(FIRST, timed(IDLE, "same", NOW, extended), NOW);
        assertEquals(Activity.IDLE, sessions.snapshot(FIRST, NOW).activity());
        assertEquals(Activity.UNKNOWN, sessions.snapshot(FIRST, LIMIT).activity());
    }

    @Test
    void tiedBlockingSignalsPreventAvailabilityUntilTheLastDeadline() {
        var early = NOW.plusSeconds(1);
        var late = NOW.plusSeconds(4);
        for (var blocker : List.of(BUSY, ASSIGNED, PENDING)) {
            var first = new Observation("other", "short", OptionalLong.empty(), NOW, early, blocker);
            var second = new Observation("other", "long", OptionalLong.empty(), NOW, late, blocker);
            for (var order : List.of(List.of(first, second), List.of(second, first))) {
                var sessions = ready(FIRST);
                order.forEach(event -> sessions.observe(FIRST, event, NOW));
                assertEquals(0, sessions.availableCount(PROJECT, early), blocker.name());
                assertEquals(0, sessions.availableCount(PROJECT, late.minusNanos(1)), blocker.name());
                assertEquals(1, sessions.availableCount(PROJECT, late), blocker.name());
            }
        }
    }

    @Test
    void tiedEnablingSignalsCannotExtendAvailability() {
        var early = NOW.plusSeconds(1);
        for (var signal : List.of(HEARTBEAT, IDLE, UNASSIGNED, CLEAR)) {
            var sessions = ready(FIRST);
            sessions.observe(FIRST, timed(signal, "short", NOW, early), NOW);
            assertEquals(1, sessions.availableCount(PROJECT, early.minusNanos(1)), signal.name());
            assertEquals(0, sessions.availableCount(PROJECT, early), signal.name());
        }
    }

    @Test
    void tiedContradictionsStayUncertainWhileEitherSignalRemainsFresh() {
        var sessions = ready(FIRST);
        sessions.observe(FIRST, timed(BUSY, "contradiction", NOW, LIMIT.plusSeconds(1)), NOW);
        var other = new Observation("other", "idle", OptionalLong.empty(), NOW, LIMIT.plusSeconds(2), IDLE);
        sessions.observe(FIRST, other, NOW);
        assertEquals(Activity.UNKNOWN, sessions.snapshot(FIRST, LIMIT).activity());
        assertEquals(Activity.IDLE, sessions.snapshot(FIRST, LIMIT.plusSeconds(1)).activity());
    }

    @Test
    void replayHorizonIncludesTheExactLowerBoundary() {
        var sessions = ready(FIRST);
        var edge = NOW.plus(WINDOW);
        assertFalse(sessions.observe(FIRST, event(START), edge));
        var after = edge.plusNanos(1);
        assertFalse(sessions.observe(FIRST, event(START), after));
        assertTrue(sessions.observe(FIRST, timed(HEARTBEAT, START.name(), after, after.plusSeconds(1)), after));
        assertEquals(Liveness.LIVE, sessions.snapshot(FIRST, after).liveness());
    }

    @Test
    void supersededAcceptedIdCannotBecomeAnEnd() {
        var sessions = new Sessions(WINDOW);
        var previous = timed(BUSY, "same", NOW.minusNanos(1), LIMIT);
        assertTrue(sessions.observe(FIRST, previous, NOW));
        assertTrue(sessions.observe(FIRST, event(IDLE), NOW));
        assertTrue(sessions.observe(FIRST, event(START), NOW));
        assertFalse(sessions.observe(FIRST, previous, NOW));
        var end = timed(END, "same", NOW, LIMIT);
        assertThrows(IllegalArgumentException.class, () -> sessions.observe(FIRST, end, NOW));
        assertEquals(Activity.IDLE, sessions.snapshot(FIRST, NOW).activity());
        assertEquals(Liveness.LIVE, sessions.snapshot(FIRST, NOW).liveness());
    }

    @Test
    void rejectedStaleInputDoesNotReserveAnId() {
        var sessions = ready(FIRST);
        var stale = timed(BUSY, "same", NOW.minusNanos(1), LIMIT);
        assertFalse(sessions.observe(FIRST, stale, NOW));
        assertTrue(sessions.observe(FIRST, timed(END, "same", NOW, LIMIT), NOW));
        assertEquals(Liveness.ENDED, sessions.snapshot(FIRST, NOW).liveness());
    }

    @Test
    void threeWayConflictPersistsRegardlessOfDeliveryOrder() {
        var shortIdle = timed(IDLE, "short", NOW, LIMIT);
        var longIdle = timed(IDLE, "long", NOW, LIMIT.plusSeconds(2));
        var busy = timed(BUSY, "busy", NOW, LIMIT.plusSeconds(1));
        var independent = new Observation("other", "idle", OptionalLong.empty(), NOW, LIMIT.plusSeconds(3), IDLE);
        var events = List.of(shortIdle, longIdle, busy);
        for (var first : events) {
            var pair = new ArrayList<>(events);
            pair.remove(first);
            for (var order : List.of(pair, pair.reversed())) {
                var sessions = new Sessions(WINDOW);
                sessions.observe(FIRST, first, NOW);
                order.forEach(event -> sessions.observe(FIRST, event, NOW));
                sessions.observe(FIRST, independent, NOW);
                assertEquals(Activity.UNKNOWN, sessions.snapshot(FIRST, LIMIT.plusSeconds(1)).activity());
                assertEquals(Activity.IDLE, sessions.snapshot(FIRST, LIMIT.plusSeconds(2)).activity());
            }
        }
    }

    @Test
    void invalidMetadataCannotEnterTheModel() {
        assertThrows(IllegalArgumentException.class, () -> new Sessions(Duration.ofSeconds(-1)));
        assertThrows(IllegalArgumentException.class, () -> new Key(PROJECT, " ", "s", "a"));
        assertThrows(IllegalArgumentException.class, () -> timed(IDLE, "", NOW, LIMIT));
        assertThrows(IllegalArgumentException.class, () -> timed(IDLE, "bad", NOW, NOW));
        assertThrows(IllegalArgumentException.class, () -> ordered(IDLE, -1, NOW));
    }

    @Test
    void copyIsolatesSessionEvidenceAndAcceptedIds() {
        var original = ready(FIRST, NEXT);
        original.observe(NEXT, event(END), NOW);
        var candidate = original.copy();
        var snapshot = candidate.snapshot(NOW);
        assertEquals(2, snapshot.size());
        assertEquals(Liveness.ENDED, snapshot.get(NEXT).liveness());
        assertTrue(snapshot.get(FIRST).available());
        var later = NOW.plusSeconds(1);
        var busy = timed(BUSY, "later", later, LIMIT);
        assertFalse(candidate.observe(FIRST, event(IDLE), later));
        assertTrue(candidate.observe(FIRST, busy, later));
        assertFalse(candidate.snapshot(FIRST, later).available());
        assertTrue(original.snapshot(FIRST, later).available());
        assertTrue(original.observe(FIRST, busy, later));
        assertFalse(original.observe(FIRST, event(IDLE), later));
        assertFalse(candidate.observe(NEXT, event(START), later));
        candidate.observe(FIRST, timed(END, "done", later, LIMIT), later);
        assertEquals(Liveness.LIVE, original.snapshot(FIRST, later).liveness());
        assertEquals(Liveness.UNKNOWN, original.snapshot(FIRST, LIMIT).liveness());
    }

    @Test
    void checkpointsKeepOrderingTiesTerminalKeysAndSupersededIds() {
        var original = ready(FIRST, NEXT);
        original.observe(NEXT, event(END), NOW);
        var later = NOW.plusSeconds(1);
        original.observe(FIRST, timed(BUSY, "work", later, LIMIT), later);
        original.observe(FIRST, timed(IDLE, "tie", later, LIMIT.plusSeconds(1)), later);
        var saved = original.checkpoint(later);
        var restored = Sessions.restore(WINDOW, saved);
        assertEquals(original.snapshot(later), restored.snapshot(later));
        assertEquals(Activity.UNKNOWN, restored.snapshot(FIRST, later).activity());
        assertFalse(restored.observe(NEXT, event(START), later));
        assertFalse(restored.observe(FIRST, timed(IDLE, "late", NOW, LIMIT), later));
        var conflict = timed(END, IDLE.name(), later, LIMIT);
        assertThrows(IllegalArgumentException.class, () -> restored.observe(FIRST, conflict, later));
        assertFalse(restored.observe(FIRST, event(START), later));
        var after = later.plus(WINDOW).plusSeconds(5).plusNanos(1);
        var purged = restored.checkpoint(after);
        assertTrue(purged.entries().isEmpty());
        var reopened = Sessions.restore(WINDOW, purged).copy();
        assertFalse(reopened.observe(NEXT, timed(HEARTBEAT, "beat", after, after.plusSeconds(5)), after));
        assertFalse(reopened.observe(NEXT, timed(START, "delayed", after.minusNanos(1), after.plusSeconds(5)), after));
        assertFalse(reopened.observe(NEXT, timed(START, "expired", after, after.plusNanos(1)), after.plusNanos(1)));
        var freshAt = after.plusSeconds(1);
        assertTrue(reopened.observe(FIRST, timed(START, "start", freshAt, freshAt.plusSeconds(5)), freshAt));
        assertTrue(reopened.observe(FIRST, timed(IDLE, "idle", freshAt, freshAt.plusSeconds(5)), freshAt));
        assertTrue(reopened.observe(NEXT, timed(END, "end", freshAt, freshAt.plusSeconds(5)), freshAt));
    }

    @Test
    void domainDependsOnlyOnItselfAndTheJdk() {
        var domain = new ClassFileImporter().withImportOption(new ImportOption.DoNotIncludeTests())
                .importPackages("dev.ocelle.pulse.domain");
        classes().should().onlyDependOnClassesThat()
                .resideInAnyPackage("java..", "dev.ocelle.pulse.domain..").check(domain);
    }
}
