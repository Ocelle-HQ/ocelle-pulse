// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.runtime;

import static org.junit.jupiter.api.Assertions.*;

import dev.ocelle.pulse.sqlite.SQLiteStore;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.opentelemetry.api.OpenTelemetry;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.eclipse.microprofile.health.HealthCheckResponse.Status;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HostHealthTest {
    @TempDir Path home;
    private Instant now = Instant.EPOCH;
    private final Bootstrap host = new Bootstrap(Bootstrap.queries());
    private final HostHealth health = new HostHealth(host);

    private String start() throws IOException {
        var runtime = home.resolve("run");
        host.start(Map.of("PULSE_PROJECT", "private-marker", "PULSE_STORE", "sqlite",
                "PULSE_DATA_DIR", home.toString(), "PULSE_RUN_DIR", runtime.toString()), () -> now);
        return Files.readString(runtime.resolve("read.token"));
    }

    @AfterEach
    void close() {
        host.stop();
    }

    @Test
    void emptyProjectIsHealthyWithoutRevealingIdentifiersOrCreatingState() throws IOException {
        assertThrows(SecurityException.class, () -> health.open("unavailable"));
        var grant = start();
        assertThrows(SecurityException.class, () -> health.open("untrusted"));
        var before = host.read(grant);
        var report = health.open(grant).inspect();
        check(report.startup(), "startup", Status.UP);
        check(report.readiness(), "readiness", Status.UP);
        check(report.liveness(), "liveness", Status.UP);
        assertEquals(before, host.read(grant));
        assertTrue(before.sessions().isEmpty());
    }

    @Test
    void competingEvaluationFailsClosedWithoutPublishingOrDisclosingStoreDetails() throws IOException {
        var grant = start();
        var probe = health.open(grant);
        var writer = new SQLiteStore(home.resolve("presence.db"), Duration.ofMinutes(1));
        writer.reconcile("private-marker", now.plusSeconds(1));
        check(probe.call(), "readiness", Status.DOWN);
        var telemetry = new HostTelemetry(host);
        var registry = new SimpleMeterRegistry();
        try {
            var meter = OpenTelemetry.noop().getMeter("pulse");
            var failure = assertThrows(IllegalStateException.class, () -> telemetry.capture(grant, registry, meter));
            assertEquals("Snapshot unavailable", failure.getMessage());
            assertNull(failure.getCause());
            assertTrue(registry.getMeters().isEmpty());
        } finally {
            registry.close();
        }
        now = now.plusSeconds(1);
        check(probe.call(), "readiness", Status.UP);
    }

    private static void check(HealthCheckResponse response, String name, Status status) {
        assertEquals(name, response.getName());
        assertEquals(status, response.getStatus());
        assertTrue(response.getData().isEmpty());
    }

    @Test
    void databaseFailureDropsReadinessWithoutLeakingTheCause() throws IOException {
        var grant = start();
        var probe = health.open(grant);
        var file = home.resolve("presence.db");
        var saved = Files.move(file, home.resolve("saved"));
        Files.createDirectory(file);
        var report = probe.inspect();
        check(report.liveness(), "liveness", Status.UP);
        check(report.readiness(), "readiness", Status.DOWN);
        assertThrows(SecurityException.class, () -> health.open("invalid"));
        Files.delete(file);
        Files.move(saved, file);
        check(probe.inspect().readiness(), "readiness", Status.UP);
    }

    @Test
    void failedHandoffRefreshDropsReadinessWithoutWaitingForGrantExpiry() throws IOException {
        var runtime = home.resolve("runtime");
        var settings = Map.of("PULSE_PROJECT", "project", "PULSE_STORE", "memory",
                "PULSE_RUN_DIR", runtime.toString());
        try (var active = Supervised.open(settings, () -> now)) {
            var file = runtime.resolve("read.token");
            var token = Files.readString(file);
            var probe = new HostHealth.Probe(() -> active.read(token));
            check(probe.call(), "readiness", Status.UP);
            Files.move(file, home.resolve("past"));
            Files.writeString(file, "replacement");
            assertThrows(IllegalStateException.class, active::rotate);
            check(probe.call(), "readiness", Status.DOWN);
            assertEquals("replacement", Files.readString(file));
        }
    }

    @Test
    void expiryAndStopRevokeHeldChecks() throws IOException {
        var grant = start();
        var probe = health.open(grant);
        now = now.plusSeconds(120);
        check(probe.inspect().readiness(), "readiness", Status.DOWN);
        assertThrows(SecurityException.class, () -> health.open(grant));
        host.stop();
        check(probe.inspect().liveness(), "liveness", Status.DOWN);
    }
}
