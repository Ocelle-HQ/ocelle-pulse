// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.ingest;

import static dev.ocelle.pulse.ingest.LocalObservations.Result.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.ocelle.pulse.application.Presence;
import dev.ocelle.pulse.application.PresenceCommands;
import dev.ocelle.pulse.application.Snapshot;
import dev.ocelle.pulse.domain.Observation;
import dev.ocelle.pulse.domain.Session;
import dev.ocelle.pulse.memory.MemoryStore;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class HookBridgeTest {
    private static final Instant NOW = Instant.EPOCH;
    private static final String ID = "a".repeat(32);
    private final Presence presence = new Presence(new MemoryStore(Duration.ofMinutes(1)));
    private final LocalObservations.Scope scope = new LocalObservations.Scope(ID, ID, ID);
    private final Snapshot.Position initial = presence.snapshot(ID, NOW).position();
    private final HookBridge.Stamp stamp = new HookBridge.Stamp(ID, ID, 0, 0);

    private HookBridge bridge(PresenceCommands port, Instant expiry) {
        var binding = LocalObservations.open(port, Clock.fixed(NOW, ZoneOffset.UTC), scope, expiry);
        return new HookBridge(binding, scope);
    }

    @Test
    void validatesOpaqueFieldsAndPreservesBoundaryOutcomes() {
        var bridge = bridge(presence, NOW.plusSeconds(1));
        var signal = Observation.Signal.START;
        assertEquals(REJECTED, bridge.submit(initial, stamp, "private", signal));
        assertEquals(REJECTED, bridge.submit(initial, new HookBridge.Stamp("bad", ID, 0, 0), ID, signal));
        assertEquals(REJECTED, bridge.submit(initial, new HookBridge.Stamp(ID, "bad", 0, 0), ID, signal));
        assertEquals(REJECTED, bridge.submit(initial, new HookBridge.Stamp(ID, ID, -1, 0), ID, signal));
        assertEquals(UNAUTHORIZED, bridge(presence, NOW).submit(initial, stamp, ID, signal));
        assertEquals(COMMITTED, bridge.submit(initial, stamp, ID, signal));
        assertEquals(CONFLICT, bridge.submit(initial, stamp, ID, signal));
        assertEquals(UNCHANGED, bridge.submit(initial.next(), stamp, ID, signal));
    }

    @Test
    void unavailableHostCannotExposeItsException() {
        var offline = new PresenceCommands() {
            @Override
            public Snapshot.Position observe(Snapshot.Position expected, Session.Key key,
                                             Observation event, Instant now) {
                throw new IllegalStateException("synthetic private marker");
            }

            @Override
            public Snapshot expire(String project, Instant now) {
                throw new AssertionError();
            }
        };
        var bridge = bridge(offline, NOW.plusSeconds(2));
        assertEquals(REJECTED, bridge.submit(initial, stamp, ID, Observation.Signal.START));
    }
}
