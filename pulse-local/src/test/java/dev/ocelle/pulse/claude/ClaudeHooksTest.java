// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.claude;

import static dev.ocelle.pulse.ingest.LocalObservations.Result.*;
import static org.junit.jupiter.api.Assertions.*;

import dev.ocelle.pulse.application.Presence;
import dev.ocelle.pulse.domain.Session;
import dev.ocelle.pulse.ingest.HookBridge;
import dev.ocelle.pulse.ingest.LocalObservations;
import dev.ocelle.pulse.memory.MemoryStore;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ClaudeHooksTest {
    private static final String PROJECT = "1".repeat(32);
    private static final String PROVIDER = "2".repeat(32);
    private static final String INCARNATION = "4".repeat(32);
    private static final Instant NOW = Instant.ofEpochSecond(100);
    private final Presence presence = new Presence(new MemoryStore(Duration.ofMinutes(1)));
    private final LocalObservations.Scope scope = new LocalObservations.Scope(PROJECT, PROVIDER, "3".repeat(32));
    private final LocalObservations.Binding binding = LocalObservations.open(
            presence, Clock.fixed(NOW, ZoneOffset.UTC), scope, NOW.plusSeconds(60));
    private final ClaudeHooks hooks = new ClaudeHooks(new HookBridge(binding, scope));

    private static HookBridge.Stamp stamp(int index) {
        return new HookBridge.Stamp(INCARNATION, "%032x".formatted(index), index, NOW.toEpochMilli());
    }

    private static Session.Key key(String line) {
        return new Session.Key(PROJECT, PROVIDER, line.split("\t")[1], INCARNATION);
    }

    @ParameterizedTest
    @ValueSource(strings = {"lifecycle.tsv", "cli-2.1.358.tsv"})
    void replayPreservesOneParentAndAnIndependentChild(String fixture) throws IOException {
        var lines = Files.readAllLines(Path.of("../contracts/fixtures/claude", fixture));
        assertEquals(6, lines.size());
        var parent = key(lines.getFirst());
        var child = key(lines.get(2));
        assertNotEquals(parent, child);
        var snapshot = presence.snapshot(PROJECT, NOW);
        for (int i = 0; i < lines.size(); i++) {
            var line = lines.get(i);
            assertEquals(COMMITTED, hooks.submit(snapshot.position(), stamp(i), line));
            snapshot = presence.snapshot(PROJECT, NOW);
            assertEquals(i + 1L, snapshot.position().revision());
            assertEquals(UNCHANGED, hooks.submit(snapshot.position(), stamp(i), line));
            var current = snapshot.sessions().get(parent);
            assertEquals(0, snapshot.availableCount());
            assertEquals(Session.Assignment.UNKNOWN, current.assignment());
            assertEquals(Session.Interaction.UNKNOWN, current.interaction());
            switch (i) {
                case 0 -> assertEquals(Session.Activity.UNKNOWN, current.activity());
                case 1 -> assertEquals(Session.Activity.BUSY, current.activity());
                case 2 -> assertEquals(Session.Liveness.LIVE, snapshot.sessions().get(child).liveness());
                case 3 -> {
                    assertEquals(Session.Liveness.ENDED, snapshot.sessions().get(child).liveness());
                    assertEquals(Session.Activity.BUSY, current.activity());
                }
                case 4 -> {
                    assertEquals(Session.Activity.IDLE, current.activity());
                    assertEquals(Session.Liveness.LIVE, current.liveness());
                }
                default -> assertEquals(Session.Liveness.ENDED, current.liveness());
            }
        }
        assertEquals(2, snapshot.sessions().size());
    }

    @Test
    void unsupportedOrMalformedSignalsLeaveNoEvidence() {
        var before = presence.snapshot(PROJECT, NOW);
        for (var line : List.of("Stop", "Stop\t", "Stop\tbad", "Stop\t" + PROJECT + "\tmarker",
                "PermissionRequest\t" + PROJECT, "Stop\t" + PROJECT + "\n", "x".repeat(2048))) {
            assertEquals(REJECTED, hooks.submit(before.position(), stamp(1), line));
        }
        assertEquals(REJECTED, hooks.submit(before.position(), stamp(1), null));
        assertEquals(before, presence.snapshot(PROJECT, NOW));
    }
}
