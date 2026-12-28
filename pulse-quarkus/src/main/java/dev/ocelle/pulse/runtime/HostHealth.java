// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.runtime;

import io.quarkus.arc.Unremovable;
import io.smallrye.health.ResponseProvider;
import jakarta.inject.Singleton;
import org.eclipse.microprofile.health.HealthCheck;
import org.eclipse.microprofile.health.HealthCheckResponse;

/** Private in-process access. No health endpoint or globally registered probes. */
@Singleton
@Unremovable
public final class HostHealth {
    private static final ResponseProvider RESPONSES = new ResponseProvider();
    private final Bootstrap host;

    HostHealth(Bootstrap host) {
        this.host = host;
    }

    /** Hold only for the lifetime of the read grant. Reopen after every rotation. */
    public Probe open(String grant) {
        var probe = new Probe(() -> {
            host.read(grant);
            host.check(grant);
        });
        if (probe.inspect().liveness().getStatus() != HealthCheckResponse.Status.UP) {
            throw new SecurityException("Health access denied");
        }
        return probe;
    }

    public record Report(HealthCheckResponse startup, HealthCheckResponse readiness,
                         HealthCheckResponse liveness) {
        private static Report status(boolean live, boolean ready) {
            return new Report(result("startup", live), result("readiness", ready), result("liveness", live));
        }

        private static HealthCheckResponse result(String name, boolean up) {
            return RESPONSES.createResponseBuilder().name(name).status(up).build();
        }
    }

    /** A private MicroProfile readiness check with no automatic discovery. */
    public static final class Probe implements HealthCheck {
        private final Runnable authorizedRead;

        Probe(Runnable authorizedRead) {
            this.authorizedRead = authorizedRead;
        }

        @Override
        public HealthCheckResponse call() {
            return inspect().readiness();
        }

        /** Use a single authorized read for all three checks. A revoked probe always reports down. */
        public Report inspect() {
            try {
                authorizedRead.run();
                return Report.status(true, true);
            } catch (SecurityException unavailable) {
                return Report.status(false, false);
            } catch (RuntimeException storageFailure) {
                return Report.status(true, false);
            }
        }
    }
}
