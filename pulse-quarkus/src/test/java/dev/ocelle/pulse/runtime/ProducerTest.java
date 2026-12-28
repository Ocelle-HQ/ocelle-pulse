// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.runtime;

import static org.junit.jupiter.api.Assertions.*;

import dev.ocelle.pulse.ingest.HookBridge.Stamp;
import dev.ocelle.pulse.ingest.LocalObservations.Result;
import dev.ocelle.pulse.ingest.LocalObservations.Scope;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.api.io.TempDir;

class ProducerTest {
    @TempDir Path home;

    @ParameterizedTest
    @EnumSource(SupervisedProducers.Provider.class)
    void scopedHookUpdatesTheAuthorizedSnapshotAndDisconnectRevokesIt(SupervisedProducers.Provider provider) throws Exception {
        String project = "a".repeat(32);
        var run = home.resolve("run");
        var settings = Map.of("PULSE_PROJECT", project, "PULSE_STORE", "memory", "PULSE_RUN_DIR", run.toString());
        var scope = new Scope(project, "b".repeat(32), "c".repeat(32));
        var foreign = new Scope("d".repeat(32), scope.provider(), scope.source());
        var expiry = Instant.EPOCH.plusSeconds(30);
        try (var host = Supervised.open(settings, () -> Instant.EPOCH)) {
            var grant = Files.readString(run.resolve("read.token"));
            var initial = host.read(grant);
            assertTrue(initial.sessions().isEmpty());
            assertThrows(SecurityException.class, () -> host.connect(provider, foreign, expiry));
            var producer = host.connect(provider, scope, expiry);
            var stamp = new Stamp(producer.incarnation(), "f".repeat(32), 1, 0);
            String frame = "SessionStart\t" + "0".repeat(32);
            try (producer) {
                assertEquals(Result.REJECTED, producer.submit(initial.position(), stamp, frame + "\tprompt"));
                assertEquals(initial, host.read(grant));
                assertEquals(Result.COMMITTED, producer.submit(initial.position(), stamp, frame));
            }
            var started = host.read(grant);
            assertEquals(1, started.sessions().size());
            assertEquals(0, started.availableCount());
            assertEquals(Result.UNAUTHORIZED, producer.submit(started.position(), stamp, frame));
            assertEquals(started, host.read(grant));
        }
    }
}
