// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.runtime;

import static org.junit.jupiter.api.Assertions.*;

import dev.ocelle.pulse.application.Snapshot;
import dev.ocelle.pulse.domain.Session;
import dev.ocelle.pulse.ingest.HookBridge.Stamp;
import dev.ocelle.pulse.ingest.LocalObservations.Result;
import dev.ocelle.pulse.ingest.LocalObservations.Scope;
import dev.ocelle.pulse.kitty.KittyClaims;
import dev.ocelle.pulse.runtime.SupervisedProducers.Fact;
import dev.ocelle.pulse.runtime.SupervisedProducers.Launch;
import dev.ocelle.pulse.runtime.SupervisedProducers.Provider;
import dev.ocelle.pulse.speckit.SpecKitLinks;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SupervisedOfficeTest {
    private static final String PROJECT = "a".repeat(32);
    private static final Scope SCOPE = new Scope(PROJECT, "b".repeat(32), "c".repeat(32));
    private static final Path FIXTURES = Path.of("..", "contracts", "fixtures");
    private static final Instant LIMIT = Instant.EPOCH.plusSeconds(60);
    private static final String START = "SessionStart\t";
    private static final String BUSY = "UserPromptSubmit\t";
    private static final String IDLE = "Stop\t";
    private static final String MARKER = "private-prompt-marker";
    private final Bootstrap bootstrap = new Bootstrap(Bootstrap.queries());
    private final SupervisedProducers host = new SupervisedProducers(bootstrap);
    @TempDir Path home;
    private Instant now = Instant.EPOCH;
    private int sequence;
    private String grant;

    private void start(String store) throws IOException {
        var run = home.resolve("run");
        var settings = new HashMap<>(Map.of("PULSE_PROJECT", PROJECT, "PULSE_STORE", store,
                "PULSE_RUN_DIR", run.toString()));
        if ("sqlite".equals(store)) {
            settings.put("PULSE_DATA_DIR", home.toString());
        }
        bootstrap.start(settings, () -> now);
        grant = Files.readString(run.resolve("read.token"));
    }

    @AfterEach
    void shutdown() {
        bootstrap.stop();
    }

    private static String id(int number) {
        return "%032x".formatted(number);
    }

    private Stamp stamp(Launch launch) {
        return new Stamp(launch.incarnation(), id(++sequence), sequence, now.toEpochMilli());
    }

    private void submit(Launch launch, String event, int desk) {
        assertEquals(Result.COMMITTED, launch.submit(host.position(grant), stamp(launch), event + id(desk)));
    }

    private void observe(Launch launch, int desk, Fact fact) {
        assertEquals(Result.COMMITTED, launch.observe(host.position(grant), stamp(launch), id(desk), fact));
    }

    private void counts(int busy, int available) {
        var view = bootstrap.read(grant);
        assertEquals(10, view.sessions().size());
        assertEquals(busy, view.sessions().values().stream().filter(s -> s.activity() == Session.Activity.BUSY).count());
        assertEquals(available, view.availableCount());
    }

    @Test
    void tenDesksRetainIndependentLivenessAssignmentAndInteraction() throws IOException {
        start("memory");
        try (var launch = host.connect(Provider.CODEX, SCOPE, LIMIT)) {
            // Desk ten starts earlier so only its liveness expires while its other facts remain fresh.
            submit(launch, START, 10);
            now = now.plusSeconds(6);
            for (int desk = 1; desk < 10; desk++) {
                submit(launch, START, desk);
                submit(launch, desk <= 6 ? BUSY : IDLE, desk);
            }
            submit(launch, IDLE, 10);
            counts(6, 0);
            for (int desk = 7; desk <= 10; desk++) {
                observe(launch, desk, Fact.UNASSIGNED);
                observe(launch, desk, Fact.CLEAR);
            }
            counts(6, 4);
            var delayed = stamp(launch);
            now = now.plusSeconds(3);
            for (int desk = 7; desk <= 10; desk++) {
                submit(launch, BUSY, desk);
            }
            assertEquals(Result.UNCHANGED, launch.submit(host.position(grant), delayed, IDLE + id(7)));
            counts(10, 0);
            now = now.plusSeconds(3);
            for (int desk = 7; desk <= 10; desk++) {
                submit(launch, IDLE, desk);
            }
            counts(6, 4);
            now = Instant.EPOCH.plusSeconds(30);
            counts(6, 3);
            observe(launch, 9, Fact.PENDING);
            counts(6, 2);
        }
    }

    @Test
    void explicitAssociationsStayReadOnlyWhenATurnFinishes() throws IOException {
        start("memory");
        try (var launch = host.connect(Provider.CLAUDE, SCOPE, LIMIT)) {
            submit(launch, START, 1);
            observe(launch, 1, Fact.ASSIGNED);
            submit(launch, IDLE, 1);
            var key = new Session.Key(PROJECT, SCOPE.provider(), id(1), launch.incarnation());
            var wp = new KittyClaims.Work(PROJECT, id(2), "WP01");
            var report = KittyClaims.Report.read(wp, "example-01ABCDE1", "3.2.7",
                    Files.readAllBytes(FIXTURES.resolve("kitty/current.json")), now,
                    List.of(new KittyClaims.Claim(wp, key, now, LIMIT)));
            var task = new SpecKitLinks.Task(PROJECT, id(3), "T001");
            var input = new SpecKitLinks.Input(task, now, "1.5.1",
                    Files.readAllBytes(FIXTURES.resolve("speckit/generated.md")),
                    List.of(new SpecKitLinks.Evidence(task, key, now, LIMIT)));
            var before = bootstrap.read(grant);
            assertEquals(Session.Assignment.ASSIGNED, before.sessions().get(key).assignment());
            assertEquals(0, before.availableCount());
            assertThrows(SecurityException.class, () -> host.claim("wrong", wp, report));
            assertThrows(SecurityException.class, () -> host.task("wrong", task, input));
            assertEquals(key, host.claim(grant, wp, report).session().orElseThrow());
            var result = host.task(grant, task, input);
            assertEquals(key, result.session().orElseThrow());
            assertEquals(SpecKitLinks.Checkbox.OPEN, result.checkbox());
            assertEquals(before, bootstrap.read(grant));
            now = now.plusSeconds(30);
            assertTrue(host.claim(grant, wp, report).session().isEmpty());
            assertTrue(host.task(grant, task, input).session().isEmpty());
        }
    }

    @Test
    void scopesAndRevocationGuardThePersistentProjection() throws IOException {
        assertThrows(SecurityException.class, () -> host.connect(Provider.GEMINI, SCOPE, LIMIT));
        start("sqlite");
        assertThrows(SecurityException.class, () -> host.connect(Provider.GEMINI, SCOPE, now));
        assertThrows(SecurityException.class, () -> host.connect(Provider.GEMINI, SCOPE, now.plusSeconds(121)));
        var initial = host.position(grant);
        var foreign = new Snapshot.Position(id(9), initial.generation(), initial.revision());
        var frame = START + id(1);
        var first = host.connect(Provider.GEMINI, SCOPE, LIMIT);
        var original = stamp(first);
        try (first) {
            assertEquals(Result.REJECTED, first.submit(foreign, original, frame));
            assertEquals(Result.REJECTED, first.submit(initial, original, frame + MARKER));
            assertEquals(Result.REJECTED, first.submit(initial, original, IDLE + id(1)));
            assertEquals(Result.UNAUTHORIZED, first.submit(initial, null, frame));
            assertEquals(initial, host.position(grant));
            assertEquals(Result.COMMITTED, first.submit(initial, original, frame));
            assertEquals(Result.UNCHANGED, first.submit(host.position(grant), original, frame));
            submit(first, "BeforeAgent\t", 1);
            submit(first, "AfterAgent\t", 1);
            submit(first, "SessionEnd\t", 1);
            assertEquals(Result.UNCHANGED, first.submit(host.position(grant), stamp(first), frame));
        }
        var ended = host.position(grant);
        assertEquals(Result.UNAUTHORIZED, first.observe(ended, original, id(1), Fact.HEARTBEAT));
        try (var next = host.connect(Provider.GEMINI, SCOPE, LIMIT)) {
            assertNotEquals(first.incarnation(), next.incarnation());
            assertEquals(Result.UNAUTHORIZED, next.submit(ended, original, frame));
            assertEquals(ended, host.position(grant));
            submit(next, START, 1);
            assertEquals(2, bootstrap.read(grant).sessions().size());
            assertEquals(1, bootstrap.read(grant).sessions().values().stream()
                    .filter(session -> session.liveness() == Session.Liveness.ENDED).count());
            now = LIMIT;
            assertEquals(Result.UNAUTHORIZED, next.submit(host.position(grant), stamp(next), frame));
        }
        bootstrap.stop();
        assertFalse(Files.readString(home.resolve("presence.db"), StandardCharsets.ISO_8859_1).contains(MARKER));
    }

    @Test
    void shutdownInvalidatesOutstandingLaunches() throws IOException {
        start("memory");
        try (var launch = host.connect(Provider.CODEX, SCOPE, LIMIT)) {
            var initial = host.position(grant);
            bootstrap.stop();
            assertEquals(Result.UNAUTHORIZED, launch.submit(initial, stamp(launch), START + id(1)));
            assertThrows(SecurityException.class, () -> host.connect(Provider.CODEX, SCOPE, LIMIT));
        }
    }
}
