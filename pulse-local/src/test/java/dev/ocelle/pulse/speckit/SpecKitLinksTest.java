// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.speckit;

import static dev.ocelle.pulse.speckit.SpecKitLinks.Status.*;
import static org.junit.jupiter.api.Assertions.*;

import dev.ocelle.pulse.application.Presence;
import dev.ocelle.pulse.domain.Observation;
import dev.ocelle.pulse.domain.Session.Key;
import dev.ocelle.pulse.memory.MemoryStore;
import dev.ocelle.pulse.speckit.SpecKitLinks.Evidence;
import dev.ocelle.pulse.speckit.SpecKitLinks.Task;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class SpecKitLinksTest {
    private static final String PROJECT = "1".repeat(32);
    private static final String FIRST = "2".repeat(32);
    private static final String NEXT = "3".repeat(32);
    private static final String VERSION = "1.5.1";
    private static final String ID = "T001";
    private static final Task TASK = new Task(PROJECT, FIRST, ID);
    private static final Task OTHER = new Task(PROJECT, NEXT, ID);
    private static final Key SESSION = new Key(PROJECT, "4".repeat(32), "5".repeat(32), "6".repeat(32));
    private static final Instant NOW = Instant.EPOCH;
    private static final Instant LIMIT = NOW.plusSeconds(60);
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private final Presence presence = new Presence(new MemoryStore(Duration.ofMinutes(1)));
    private final List<Evidence> links = new ArrayList<>();

    private static byte[] fixture(String name) throws IOException {
        return Files.readAllBytes(Path.of("../contracts/fixtures/speckit", name + ".md"));
    }

    private void start(Key key) {
        var before = presence.snapshot(PROJECT, NOW).position();
        var event = new Observation("runtime", "start", OptionalLong.empty(), NOW, LIMIT, Observation.Signal.START);
        presence.observe(before, key, event, NOW);
    }

    @Test
    void repeatedNumbersRequireExplicitFeatureAndSessionEvidence() throws IOException {
        var one = fixture("generated");
        var two = fixture("second");
        var grant = SpecKitLinks.open(PROJECT, LIMIT, CLOCK, presence, task ->
                new SpecKitLinks.Input(task, NOW, VERSION, task.equals(TASK) ? one : two, links));
        start(SESSION);
        var before = presence.snapshot(PROJECT, NOW);
        var query = grant.query();
        var permit = grant.permit();
        assertEquals(UNRESOLVED, query.resolve(permit, TASK).status());
        links.add(new Evidence(TASK, SESSION, NOW, LIMIT));
        var result = query.resolve(permit, TASK);
        assertEquals(CONFIRMED, result.status());
        assertEquals(Optional.of(SESSION), result.session());
        assertEquals(SpecKitLinks.Checkbox.OPEN, result.checkbox());
        var other = query.resolve(permit, OTHER);
        assertEquals(UNRESOLVED, other.status());
        assertEquals(SpecKitLinks.Checkbox.CHECKED, other.checkbox());
        assertTrue(other.session().isEmpty());
        assertEquals(before, presence.snapshot(PROJECT, NOW));
        assertArrayEquals(fixture("generated"), one);
        assertArrayEquals(fixture("second"), two);
    }

    private SpecKitLinks.Link lookup(Task task, byte[] input) {
        var grant = SpecKitLinks.open(PROJECT, LIMIT, CLOCK, presence,
                request -> new SpecKitLinks.Input(request, NOW, VERSION, input, links));
        return grant.query().resolve(grant.permit(), task);
    }

    @Test
    void generatedRowsPreserveTaskNumbersAndIgnoreStoryMarkers() throws IOException {
        var generated = fixture("generated");
        for (String id : List.of(ID, "T003", "T010")) {
            assertEquals(SpecKitLinks.Checkbox.OPEN, lookup(new Task(PROJECT, FIRST, id), generated).checkbox());
        }
        var checked = fixture("second");
        assertEquals(SpecKitLinks.Checkbox.CHECKED, lookup(new Task(PROJECT, NEXT, "T002"), checked).checkbox());
        assertEquals(SpecKitLinks.Checkbox.UNKNOWN, lookup(new Task(PROJECT, NEXT, "T999"), checked).checkbox());
        start(SESSION);
        links.add(new Evidence(OTHER, SESSION, NOW, LIMIT));
        assertEquals(CONFIRMED, lookup(OTHER, checked).status());
        links.clear();
        assertEquals(UNRESOLVED, lookup(OTHER, checked).status());
    }

    @Test
    void ambiguousAndExpiredEvidenceNeverRevealAKey() throws IOException {
        var input = fixture("generated");
        var before = NOW.minusSeconds(1);
        links.add(new Evidence(TASK, SESSION, before, NOW));
        links.add(new Evidence(TASK, SESSION, LIMIT, LIMIT.plusSeconds(1)));
        assertEquals(STALE, lookup(TASK, input).status());
        var valid = new Evidence(TASK, SESSION, NOW, LIMIT);
        links.add(valid);
        assertEquals(STALE, lookup(TASK, input).status());
        start(SESSION);
        links.add(valid);
        assertEquals(CONFIRMED, lookup(TASK, input).status());
        var second = new Key(PROJECT, SESSION.provider(), SESSION.sessionId(), "7".repeat(32));
        start(second);
        links.add(new Evidence(TASK, second, NOW, LIMIT));
        var ambiguous = lookup(TASK, input);
        assertEquals(AMBIGUOUS, ambiguous.status());
        assertTrue(ambiguous.session().isEmpty());
        links.clear();
        links.add(valid);
        var position = presence.snapshot(PROJECT, NOW).position();
        var end = new Observation("runtime", "end", OptionalLong.empty(), NOW, LIMIT, Observation.Signal.END);
        presence.observe(position, SESSION, end, NOW);
        var stale = lookup(TASK, input);
        assertEquals(STALE, stale.status());
        assertTrue(stale.session().isEmpty());
    }

    @Test
    void malformedAndDuplicateFixturesFailClosedWithoutEchoingText() throws IOException {
        start(SESSION);
        links.add(new Evidence(TASK, SESSION, NOW, LIMIT));
        var ambiguous = lookup(TASK, fixture("duplicate"));
        assertEquals(AMBIGUOUS, ambiguous.status());
        assertTrue(ambiguous.session().isEmpty());
        var text = "- [ ] T001 SYNTHETIC_PRIVATE_MARKER";
        var charset = java.nio.charset.StandardCharsets.UTF_8;
        var valid = lookup(TASK, text.getBytes(charset));
        assertFalse(valid.toString().contains("SYNTHETIC_PRIVATE_MARKER"));
        for (var input : List.of(fixture("malformed"), new byte[]{(byte) 0xff}, new byte[131073],
                ("<!--\n" + text).getBytes(charset), ("~~~\n" + text).getBytes(charset),
                ("```\n" + text).getBytes(charset), ("  " + text).getBytes(charset))) {
            var result = lookup(TASK, input);
            assertEquals(UNRESOLVED, result.status());
            assertEquals(SpecKitLinks.Checkbox.UNKNOWN, result.checkbox());
            assertTrue(result.session().isEmpty());
        }
    }

    @Test
    void unsupportedReleaseOrMissingFileCannotConfirmLinks() {
        var unavailable = SpecKitLinks.open(PROJECT, LIMIT, CLOCK, presence, task -> {
            throw new IOException("SYNTHETIC_PRIVATE_MARKER");
        });
        var unsupported = SpecKitLinks.open(PROJECT, LIMIT, CLOCK, presence,
                task -> new SpecKitLinks.Input(task, NOW, "1.5.0", fixture("generated"), links));
        for (var grant : List.of(unavailable, unsupported)) {
            var result = grant.query().resolve(grant.permit(), TASK);
            assertEquals(SpecKitLinks.Checkbox.UNKNOWN, result.checkbox());
            assertEquals(UNRESOLVED, result.status());
            assertFalse(result.toString().contains("SYNTHETIC_PRIVATE_MARKER"));
        }
    }

    @Test
    void refusesStaleMismatchedOrAbsentSourceResults() {
        var mismatched = SpecKitLinks.open(PROJECT, LIMIT, CLOCK, presence,
                task -> new SpecKitLinks.Input(OTHER, NOW, VERSION, fixture("second"), links));
        assertEquals(UNRESOLVED, mismatched.query().resolve(mismatched.permit(), TASK).status());
        var missing = SpecKitLinks.open(PROJECT, LIMIT, CLOCK, presence, task -> null);
        assertEquals(UNRESOLVED, missing.query().resolve(missing.permit(), TASK).status());
        for (var captured : List.of(NOW.minusSeconds(30), NOW.plusSeconds(1))) {
            var stale = SpecKitLinks.open(PROJECT, LIMIT, CLOCK, presence,
                    task -> new SpecKitLinks.Input(task, captured, VERSION, fixture("generated"), links));
            assertEquals(STALE, stale.query().resolve(stale.permit(), TASK).status());
        }
    }

    @Test
    void expiryDuringSourceOrSnapshotLookupPreventsDisclosure() {
        var time = new AtomicReference<>(NOW);
        start(SESSION);
        links.add(new Evidence(TASK, SESSION, NOW, LIMIT));
        for (boolean slowSource : List.of(true, false)) {
            time.set(NOW);
            var grant = SpecKitLinks.open(PROJECT, LIMIT, time::get, (project, now) -> {
                time.set(LIMIT);
                return presence.snapshot(project, now);
            }, task -> {
                if (slowSource) {
                    time.set(LIMIT);
                }
                return new SpecKitLinks.Input(task, NOW, VERSION, fixture("generated"), links);
            });
            var query = grant.query();
            var permit = grant.permit();
            assertThrows(SecurityException.class, () -> query.resolve(permit, TASK));
        }
    }

    @Test
    void missingCaptureAndHiddenDuplicatesCannotConfirm() throws IOException {
        start(SESSION);
        links.add(new Evidence(TASK, SESSION, NOW, LIMIT));
        var absent = SpecKitLinks.open(PROJECT, LIMIT, CLOCK, presence,
                task -> new SpecKitLinks.Input(task, null, VERSION, fixture("generated"), links));
        assertEquals(UNRESOLVED, absent.query().resolve(absent.permit(), TASK).status());
        var valid = "- [ ] T001 Task\n";
        for (String gap : List.of("  ", "\t")) {
            var input = (valid + "-" + gap + "[x] T001 Duplicate").getBytes(java.nio.charset.StandardCharsets.UTF_8);
            assertEquals(UNRESOLVED, lookup(TASK, input).status());
        }
    }

    @Test
    void failedOrSlowSnapshotCannotDiscloseExpiredEvidence() {
        var time = new AtomicReference<>(NOW);
        start(SESSION);
        links.add(new Evidence(TASK, SESSION, NOW, NOW.plusSeconds(1)));
        SpecKitLinks.Source source = task -> new SpecKitLinks.Input(task, NOW, VERSION, fixture("generated"), links);
        var failed = SpecKitLinks.open(PROJECT, LIMIT, CLOCK, (project, now) -> {
            throw new IllegalStateException("SYNTHETIC_PRIVATE_MARKER");
        }, source);
        assertEquals(UNRESOLVED, failed.query().resolve(failed.permit(), TASK).status());
        for (var delay : List.of(1, 30)) {
            time.set(NOW);
            var slow = SpecKitLinks.open(PROJECT, LIMIT, time::get, (project, now) -> {
                time.set(now.plusSeconds(delay));
                return presence.snapshot(project, now);
            }, source);
            var result = slow.query().resolve(slow.permit(), TASK);
            assertEquals(STALE, result.status());
            assertTrue(result.session().isEmpty());
        }
    }

    @Test
    void expiredForeignAndCrossProjectRequestsNeverReachTheSource() {
        SpecKitLinks.Source source = task -> fail("Authorisation must precede discovery");
        var grant = SpecKitLinks.open(PROJECT, LIMIT, CLOCK, presence, source);
        var expired = SpecKitLinks.open(PROJECT, NOW, CLOCK, presence, source);
        var expiredPermit = expired.permit();
        var query = grant.query();
        var forbidden = expired.query();
        var permit = grant.permit();
        var other = new Task("8".repeat(32), FIRST, ID);
        assertThrows(SecurityException.class, () -> forbidden.resolve(expiredPermit, TASK));
        assertThrows(SecurityException.class, () -> query.resolve(expiredPermit, TASK));
        assertThrows(SecurityException.class, () -> query.resolve(permit, other));
        assertThrows(IllegalArgumentException.class, () -> new Evidence(other, SESSION, NOW, LIMIT));
        assertThrows(IllegalArgumentException.class, () -> new Evidence(TASK, SESSION, NOW, NOW));
        assertThrows(IllegalArgumentException.class, () -> new Task(PROJECT, FIRST, "bad"));
        assertThrows(IllegalArgumentException.class, () -> new Task(PROJECT, "specs/path", ID));
    }
}
