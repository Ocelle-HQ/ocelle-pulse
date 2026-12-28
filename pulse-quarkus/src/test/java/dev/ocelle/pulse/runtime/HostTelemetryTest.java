// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.runtime;

import static org.junit.jupiter.api.Assertions.*;

import dev.ocelle.pulse.ingest.HookBridge.Stamp;
import dev.ocelle.pulse.ingest.LocalObservations.Result;
import dev.ocelle.pulse.ingest.LocalObservations.Scope;
import dev.ocelle.pulse.runtime.SupervisedProducers.Provider;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.opentelemetry.sdk.metrics.SdkMeterProvider;
import io.opentelemetry.sdk.resources.Resource;
import io.opentelemetry.sdk.testing.exporter.InMemoryMetricReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HostTelemetryTest {
    private static final String PROJECT = "a".repeat(32);
    private static final Map<String, Long> TOTALS = Map.of(
            "pulse.sessions.retained", 10L, "pulse.sessions.available", 0L);
    private final Bootstrap host = new Bootstrap(Bootstrap.queries());
    @TempDir Path home;

    @AfterEach
    void shutdown() {
        host.stop();
    }

    @Test
    void onlyAuthorizedExplicitCapturesReachLocalCollectors() throws IOException {
        var run = home.resolve("run");
        host.start(Map.of("PULSE_PROJECT", PROJECT, "PULSE_STORE", "memory",
                "PULSE_RUN_DIR", run.toString()), () -> Instant.EPOCH);
        var grant = Files.readString(run.resolve("read.token"));
        var telemetry = new HostTelemetry(host);
        var reader = InMemoryMetricReader.create();
        var registry = new SimpleMeterRegistry();
        try (var provider = SdkMeterProvider.builder().setResource(Resource.empty())
                     .registerMetricReader(reader).build()) {
            var meter = provider.get("pulse");
            new HostHealth(host).open(grant).inspect();
            assertThrows(SecurityException.class, () -> telemetry.capture("untrusted", registry, meter));
            assertTrue(reader.collectAllMetrics().isEmpty());
            assertTrue(registry.getMeters().isEmpty());
            telemetry.capture(grant, registry, meter);
            assertEquals(2, registry.getMeters().size());
            assertEquals(2, reader.collectAllMetrics().size());
            populate(grant);
            telemetry.capture(grant, registry, meter);
            host.stop();
            assertThrows(SecurityException.class, () -> telemetry.capture(grant, registry, meter));
            assertEquals(2, registry.getMeters().size());
            TOTALS.forEach((name, total) -> {
                var summary = registry.get(name).summary();
                assertEquals(2, summary.count());
                assertEquals(total.doubleValue(), summary.totalAmount());
                assertTrue(summary.getId().getTags().isEmpty());
            });
            var signals = reader.collectAllMetrics();
            assertEquals(2, signals.size());
            for (var metric : signals) {
                var points = metric.getHistogramData().getPoints();
                assertEquals(1, points.size());
                var point = points.iterator().next();
                assertTrue(point.getAttributes().isEmpty());
                assertTrue(point.getExemplars().isEmpty());
                assertEquals(2, point.getCount());
                assertEquals(TOTALS.get(metric.getName()).doubleValue(), point.getSum());
                assertFalse(metric.toString().contains(grant));
                assertFalse(metric.toString().contains(PROJECT));
                assertFalse(metric.toString().contains(home.toString()));
            }
        } finally {
            registry.close();
        }
    }

    private void populate(String grant) {
        var producers = new SupervisedProducers(host);
        var scope = new Scope(PROJECT, "b".repeat(32), "c".repeat(32));
        try (var launch = producers.connect(Provider.CODEX, scope, Instant.EPOCH.plusSeconds(60))) {
            for (int i = 1; i <= 10; i++) {
                var id = "%032x".formatted(i);
                var stamp = new Stamp(launch.incarnation(), id, i, 0);
                assertEquals(Result.COMMITTED, launch.submit(producers.position(grant), stamp, "SessionStart\t" + id));
            }
        }
    }
}
