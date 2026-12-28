// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.codex;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import dev.ocelle.pulse.application.Presence;
import dev.ocelle.pulse.domain.Session;
import dev.ocelle.pulse.ingest.HookBridge;
import dev.ocelle.pulse.ingest.LocalObservations;
import dev.ocelle.pulse.ingest.LocalObservations.Result;
import dev.ocelle.pulse.memory.MemoryStore;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class CodexHooksTest {
    @Test
    void replayTurnAndRejectUnverifiedSignals() throws IOException {
        var now = Instant.ofEpochMilli(1700000000000L);
        var presence = new Presence(new MemoryStore(Duration.ofMinutes(2)));
        var project = "1".repeat(32);
        var scope = new LocalObservations.Scope(project, "2".repeat(32), "3".repeat(32));
        var binding = LocalObservations.open(presence, Clock.fixed(now, ZoneOffset.UTC), scope, now.plusSeconds(5));
        var hooks = new CodexHooks(new HookBridge(binding, scope));
        var turn = Files.readAllLines(Path.of("../contracts/fixtures/codex/turn.tsv"));
        assertEquals(3, turn.size());
        var key = new Session.Key(project, scope.provider(), "b5fa213aa3c3010ff15263699c69cdce", "5".repeat(32));
        for (int i = 0; i < turn.size(); i++) {
            var stamp = new HookBridge.Stamp(key.incarnation(), "%032x".formatted(i + 1), i, now.toEpochMilli());
            var expected = presence.snapshot(project, now).position();
            assertEquals(Result.COMMITTED, hooks.submit(expected, stamp, turn.get(i)));
            var after = presence.snapshot(project, now);
            assertEquals(expected.next(), after.position());
            assertEquals(Result.UNCHANGED, hooks.submit(after.position(), stamp, turn.get(i)));
            var session = after.sessions().get(key);
            assertEquals(Session.Liveness.LIVE, session.liveness());
            assertEquals(switch (i) {
                case 1 -> Session.Activity.BUSY;
                case 2 -> Session.Activity.IDLE;
                default -> Session.Activity.UNKNOWN;
            }, session.activity());
            assertEquals(Session.Assignment.UNKNOWN, session.assignment());
            assertEquals(Session.Interaction.UNKNOWN, session.interaction());
            assertFalse(session.available());
            assertEquals(Result.REJECTED, hooks.submit(after.position(), stamp, "Unverified\t" + key.sessionId()));
            assertEquals(Result.REJECTED, hooks.submit(after.position(), stamp, "SessionStart\tprivate-marker"));
            assertEquals(after, presence.snapshot(project, now));
        }
    }
}
