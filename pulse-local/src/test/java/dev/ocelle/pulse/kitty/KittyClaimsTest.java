// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.kitty;

import static dev.ocelle.pulse.kitty.KittyClaims.State.*;
import static org.junit.jupiter.api.Assertions.*;

import dev.ocelle.pulse.application.Presence;
import dev.ocelle.pulse.application.Snapshot;
import dev.ocelle.pulse.domain.Observation;
import dev.ocelle.pulse.domain.Observation.Signal;
import dev.ocelle.pulse.domain.Session.Key;
import dev.ocelle.pulse.kitty.KittyClaims.Claim;
import dev.ocelle.pulse.kitty.KittyClaims.Report;
import dev.ocelle.pulse.kitty.KittyClaims.Work;
import dev.ocelle.pulse.memory.MemoryStore;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class KittyClaimsTest {
    private static final String PROJECT = "a".repeat(32);
    private static final String OTHER = "b".repeat(32);
    private static final String SLUG = "example-01ABCDE1";
    private static final String VERSION = "3.2.7";
    private static final Instant NOW = Instant.EPOCH;
    private static final Instant LIMIT = NOW.plusSeconds(30);
    private static final Work ONE = new Work(PROJECT, "1".repeat(32), "WP01");
    private static final Work TWO = new Work(PROJECT, "2".repeat(32), "WP01");
    private static final Key FIRST = new Key(PROJECT, "3".repeat(32), "4".repeat(32), "5".repeat(32));
    private static final Key SECOND = new Key(PROJECT, FIRST.provider(), FIRST.sessionId(), "6".repeat(32));
    private final AtomicReference<Instant> clock = new AtomicReference<>(NOW);
    private final Presence presence = new Presence(new MemoryStore(Duration.ofMinutes(1)));
    private final Map<Work, Report> reports = new HashMap<>();
    private final KittyClaims.Binding reader = KittyClaims.open(PROJECT, LIMIT, clock::get, presence, reports::get);

    private static Path fixture(String file) {
        return Path.of("..", "contracts", "fixtures", "kitty", file + ".json");
    }

    private void observe(Key key, Signal signal) {
        var event = new Observation("source", signal.name(), OptionalLong.empty(), NOW, LIMIT, signal);
        presence.observe(presence.snapshot(PROJECT, NOW).position(), key, event, NOW);
    }

    private void publish(Work work, String file, Key... sessions) throws IOException {
        var evidence = java.util.Arrays.stream(sessions).map(key -> new Claim(work, key, NOW, LIMIT)).toList();
        var slug = work.equals(TWO) ? "second-01ABCDE2" : SLUG;
        var payload = Files.readString(fixture(file)).replace(SLUG, slug).getBytes(StandardCharsets.UTF_8);
        reports.put(work, Report.read(work, slug, VERSION, payload, NOW, evidence));
    }

    private KittyClaims.Link query(Work work) {
        return reader.endpoint().query(reader.permit(), work);
    }

    @Test
    void releaseRemovesOnlyOneMissionLinkWithoutChangingEitherSource() throws IOException {
        var before = Files.readAllBytes(fixture("current"));
        observe(FIRST, Signal.START);
        publish(ONE, "current", FIRST);
        publish(TWO, "current", FIRST);
        var original = presence.snapshot(PROJECT, NOW);
        assertEquals(CONFIRMED, query(ONE).state());
        assertEquals(Optional.of(FIRST), query(TWO).session());
        publish(ONE, "released", FIRST);
        assertEquals(UNRESOLVED, query(ONE).state());
        assertTrue(query(ONE).session().isEmpty());
        assertEquals(CONFIRMED, query(TWO).state());
        assertEquals(original, presence.snapshot(PROJECT, NOW));
        assertArrayEquals(before, Files.readAllBytes(fixture("current")));
    }

    @Test
    void aProfileCannotIdentifyAUniqueLiveIncarnation() throws IOException {
        observe(FIRST, Signal.START);
        observe(SECOND, Signal.START);
        assertEquals(UNRESOLVED, query(ONE).state());
        publish(ONE, "current");
        assertEquals(UNRESOLVED, query(ONE).state());
        publish(ONE, "current", FIRST, SECOND);
        assertEquals(AMBIGUOUS, query(ONE).state());
        assertTrue(query(ONE).session().isEmpty());
        publish(ONE, "current", FIRST, FIRST);
        assertEquals(Optional.of(FIRST), query(ONE).session());
        observe(FIRST, Signal.IDLE);
        assertEquals(CONFIRMED, query(ONE).state());
        observe(FIRST, Signal.END);
        assertEquals(STALE, query(ONE).state());
        assertTrue(query(ONE).session().isEmpty());
    }

    @Test
    void missingOrStaleEvidenceCannotConfirm() throws IOException {
        publish(ONE, "current", FIRST);
        assertEquals(STALE, query(ONE).state());
        observe(FIRST, Signal.START);
        var bytes = Files.readAllBytes(fixture("current"));
        var old = new Claim(ONE, FIRST, NOW.minusSeconds(1), NOW);
        var other = new Claim(TWO, FIRST, NOW, LIMIT);
        reports.put(ONE, Report.read(ONE, SLUG, VERSION, bytes, NOW, List.of(other)));
        assertEquals(UNRESOLVED, query(ONE).state());
        reports.put(ONE, Report.read(ONE, SLUG, VERSION, bytes, NOW, List.of(old)));
        assertEquals(STALE, query(ONE).state());
        var later = new Claim(ONE, FIRST, NOW.plusNanos(1), LIMIT);
        reports.put(ONE, Report.read(ONE, SLUG, VERSION, bytes, NOW, List.of(later)));
        assertEquals(STALE, query(ONE).state());
        for (var captured : List.of(NOW.minusSeconds(30), NOW.plusSeconds(1))) {
            reports.put(ONE, Report.read(ONE, SLUG, VERSION, bytes, captured, List.of(other)));
            assertEquals(STALE, query(ONE).state());
        }
        publish(TWO, "current", FIRST);
        reports.put(ONE, reports.get(TWO));
        assertEquals(UNRESOLVED, query(ONE).state());
    }

    @Test
    void invalidStatusAndUnknownVersionsNeverAssociate() throws IOException {
        var current = Files.readString(fixture("current"));
        observe(FIRST, Signal.START);
        var claims = List.of(new Claim(ONE, FIRST, NOW, LIMIT));
        for (var payload : List.of(
                current.replace(SLUG, "other"),
                current.replace(SLUG, ""),
                current.replace("WP01", "WP02"),
                current.replace("WP01", ""),
                current.replace("in_progress", "for_review"),
                current.replace("synthetic", ""),
                current.replace("agent", "historical_agent"),
                current.replace("total_wps", "other_field"),
                current.replace("lane", "other_field"),
                current.replace("false", "true"),
                current.replace("fresh", "stale"),
                current.replace("status", "missing"),
                current.replace("false", "null"),
                current.replace("\"WP01\"", "null"),
                current + " {}",
                "{\"work_packages\":[{\"id\":\"WP01\"},{\"id\":\"WP01\"}]}",
                "{\"total_wps\":1,\"total_wps\":2}",
                "{\"work_packages\":{}}", "{")) {
            reports.put(ONE, Report.read(ONE, SLUG, VERSION, payload.getBytes(StandardCharsets.UTF_8), NOW, claims));
            assertTrue(query(ONE).session().isEmpty());
        }
        var bytes = current.getBytes(StandardCharsets.UTF_8);
        reports.put(ONE, Report.read(ONE, SLUG, "3.2.8", bytes, NOW, claims));
        assertEquals(UNRESOLVED, query(ONE).state());
        reports.put(ONE, Report.read(ONE, SLUG, VERSION, null, NOW, claims));
        assertEquals(UNRESOLVED, query(ONE).state());
        reports.put(ONE, Report.read(ONE, SLUG, VERSION, new byte[262145], NOW, claims));
        assertEquals(UNRESOLVED, query(ONE).state());
    }

    @Test
    void rejectsWrongScopeOrExpiredReadGrant() throws IOException {
        var other = new Work(OTHER, ONE.mission(), ONE.wp());
        var endpoint = reader.endpoint();
        var permit = reader.permit();
        var foreign = KittyClaims.open(PROJECT, LIMIT, clock::get, presence, reports::get).permit();
        assertThrows(SecurityException.class, () -> endpoint.query(foreign, ONE));
        assertThrows(SecurityException.class, () -> endpoint.query(permit, other));
        publish(ONE, "current", FIRST);
        var wrong = new Snapshot(new Snapshot.Position(OTHER, UUID.randomUUID(), 1), Map.of());
        var scoped = KittyClaims.open(PROJECT, LIMIT, clock::get, (project, at) -> wrong, reports::get);
        var wrongEndpoint = scoped.endpoint();
        var wrongPermit = scoped.permit();
        assertThrows(SecurityException.class, () -> wrongEndpoint.query(wrongPermit, ONE));
        var slow = KittyClaims.open(PROJECT, LIMIT, clock::get, (project, at) -> {
            clock.set(LIMIT);
            return presence.snapshot(project, at);
        }, reports::get);
        var slowEndpoint = slow.endpoint();
        var slowPermit = slow.permit();
        assertThrows(SecurityException.class, () -> slowEndpoint.query(slowPermit, ONE));
        assertThrows(SecurityException.class, () -> endpoint.query(permit, ONE));
    }

    @Test
    void rejectsLabelsPathsAndCrossProjectClaims() {
        var other = new Key(OTHER, FIRST.provider(), FIRST.sessionId(), FIRST.incarnation());
        var mission = ONE.mission();
        assertThrows(IllegalArgumentException.class, () -> new Claim(ONE, other, NOW, LIMIT));
        assertThrows(IllegalArgumentException.class, () -> new Claim(ONE, FIRST, NOW, NOW));
        assertThrows(IllegalArgumentException.class, () -> new Work(PROJECT, SLUG, "WP01"));
        assertThrows(IllegalArgumentException.class, () -> new Work(PROJECT, mission, "tasks/WP01"));
    }

    @Test
    void checksGrantAndClaimAgainAfterSlowReads() throws IOException {
        observe(FIRST, Signal.START);
        var claim = new Claim(ONE, FIRST, NOW, NOW.plusSeconds(1));
        var active = Report.read(ONE, SLUG, VERSION, Files.readAllBytes(fixture("current")), NOW, List.of(claim));
        var slow = KittyClaims.open(PROJECT, LIMIT, clock::get, presence, work -> {
            clock.set(NOW.plusSeconds(1));
            return active;
        });
        assertEquals(STALE, slow.endpoint().query(slow.permit(), ONE).state());
        var absent = KittyClaims.open(PROJECT, LIMIT, clock::get, presence, work -> {
            clock.set(LIMIT);
            return null;
        });
        var endpoint = absent.endpoint();
        var permit = absent.permit();
        assertThrows(SecurityException.class, () -> endpoint.query(permit, ONE));
    }

    @Test
    void sourceFailureDoesNotLeakInput() {
        var unavailable = KittyClaims.open(PROJECT, LIMIT, clock::get, presence, work -> {
            throw new IllegalStateException("synthetic private data");
        });
        assertEquals(UNRESOLVED, unavailable.endpoint().query(unavailable.permit(), ONE).state());
    }

    @Test
    void failedOrDelayedPresenceReadCannotConfirm() throws IOException {
        observe(FIRST, Signal.START);
        var claim = new Claim(ONE, FIRST, NOW, NOW.plusSeconds(1));
        reports.put(ONE, Report.read(ONE, SLUG, VERSION, Files.readAllBytes(fixture("current")), NOW, List.of(claim)));
        var unavailable = KittyClaims.open(PROJECT, LIMIT, clock::get, (project, at) -> {
            throw new IllegalStateException("synthetic private data");
        }, reports::get);
        assertEquals(UNRESOLVED, unavailable.endpoint().query(unavailable.permit(), ONE).state());
        var slow = KittyClaims.open(PROJECT, LIMIT, clock::get, (project, at) -> {
            clock.set(NOW.plusSeconds(1));
            return presence.snapshot(project, at);
        }, reports::get);
        assertEquals(STALE, slow.endpoint().query(slow.permit(), ONE).state());
    }
}
