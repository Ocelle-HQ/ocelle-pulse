// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.runtime;

import dev.ocelle.pulse.application.Snapshot;
import io.micrometer.core.instrument.MeterRegistry;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.metrics.Meter;
import io.opentelemetry.context.Context;
import io.quarkus.arc.Unremovable;
import jakarta.inject.Singleton;

/** Explicit sampling only. The caller owns both local collectors and the sampling cadence. */
@Singleton
@Unremovable
public final class HostTelemetry {
    private final Bootstrap host;

    HostTelemetry(Bootstrap host) {
        this.host = host;
    }

    /** Publish only counts after a successful scoped read. Never retain the grant or snapshot. */
    public void capture(String grant, MeterRegistry registry, Meter meter) {
        Snapshot snapshot;
        try {
            snapshot = host.read(grant);
            host.check(grant);
        } catch (SecurityException denied) {
            throw new SecurityException("Telemetry access denied");
        } catch (RuntimeException unavailable) {
            // The original failure can include private store contents.
            throw new IllegalStateException("Snapshot unavailable");
        }
        record(registry, meter, "pulse.sessions.retained", snapshot.sessions().size());
        record(registry, meter, "pulse.sessions.available", snapshot.availableCount());
    }

    private static void record(MeterRegistry registry, Meter meter, String name, long count) {
        registry.summary(name).record(count);
        meter.histogramBuilder(name).ofLongs().build().record(count, Attributes.empty(), Context.root());
    }
}
