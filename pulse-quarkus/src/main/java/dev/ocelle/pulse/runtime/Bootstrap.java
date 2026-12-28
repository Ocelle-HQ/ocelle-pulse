// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.runtime;

import dev.ocelle.pulse.application.Presence;
import dev.ocelle.pulse.application.PresenceQueries;
import dev.ocelle.pulse.memory.MemoryStore;
import io.quarkus.runtime.Shutdown;
import io.quarkus.runtime.Startup;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.time.Instant;
import org.jboss.logging.Logger;

/** Transport-free composition probe. No client data enters this process. */
@Singleton
class Bootstrap {
    private static final Logger LOG = Logger.getLogger(Bootstrap.class);
    private final PresenceQueries queries;

    Bootstrap(PresenceQueries queries) {
        this.queries = queries;
    }

    @Produces
    @Singleton
    static PresenceQueries queries() {
        return new Presence(new MemoryStore(Duration.ofMinutes(1)));
    }

    @Startup
    void start() {
        var snapshot = queries.snapshot("bootstrap", Instant.now());
        LOG.infof("Pulse ready: %d", snapshot.sessions().size());
    }

    @Shutdown
    void stop() {
        LOG.info("Pulse stopped");
    }
}
