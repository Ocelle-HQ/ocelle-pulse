// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.runtime;

import dev.ocelle.pulse.application.Presence;
import dev.ocelle.pulse.application.PresenceQueries;
import dev.ocelle.pulse.application.Snapshot;
import dev.ocelle.pulse.memory.MemoryStore;
import io.quarkus.runtime.Quarkus;
import io.quarkus.runtime.Shutdown;
import io.quarkus.runtime.Startup;
import io.smallrye.common.annotation.Identifier;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.time.InstantSource;
import java.util.Map;
import org.jboss.logging.Logger;

/** Transport-free host with an isolated no-configuration probe. */
@Singleton
class Bootstrap {
    private static final Logger LOG = Logger.getLogger(Bootstrap.class);
    private final PresenceQueries probe;
    private Supervised host;

    Bootstrap(@Identifier("probe") PresenceQueries probe) {
        this.probe = probe;
    }

    // A normal-scoped CDI proxy creates the probe store only on first use.
    @Produces
    @ApplicationScoped
    @Identifier("probe")
    static PresenceQueries queries() {
        return new Presence(new MemoryStore(Duration.ofMinutes(1)));
    }

    @Startup
    void start() {
        start(System.getenv(), InstantSource.system());
    }

    synchronized void start(Map<String, String> env, InstantSource clock) {
        if (Supervised.configured(env)) {
            host = Supervised.open(env, clock);
            if (java.io.File.separatorChar == '\\') {
                host.watchForStop(Quarkus::asyncExit);
            }
            LOG.info("Pulse supervised ready");
            return;
        }
        var snapshot = probe.snapshot("bootstrap", clock.instant());
        LOG.infof("Pulse ready: %d", snapshot.sessions().size());
    }

    synchronized Supervised supervisor() {
        if (host == null) {
            throw new SecurityException("Access denied");
        }
        return host;
    }

    synchronized Snapshot read(String token) {
        return supervisor().read(token);
    }

    synchronized void check(String token) {
        supervisor().authorize(token);
    }

    @Shutdown
    synchronized void stop() {
        if (host != null) {
            host.close();
        }
        LOG.info("Pulse stopped");
    }
}
