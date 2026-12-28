// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.runtime;

import dev.ocelle.pulse.application.Snapshot.Position;
import dev.ocelle.pulse.domain.Observation.Signal;
import dev.ocelle.pulse.ingest.HookBridge.Stamp;
import dev.ocelle.pulse.ingest.LocalObservations.Result;
import dev.ocelle.pulse.ingest.LocalObservations.Scope;
import dev.ocelle.pulse.kitty.KittyClaims;
import dev.ocelle.pulse.speckit.SpecKitLinks;
import io.quarkus.arc.Unremovable;
import jakarta.inject.Singleton;
import java.time.Instant;

/** Trusted in-process supervisor only. Never expose this bean or a launch handle to a hook process. */
@Singleton
@Unremovable
public final class SupervisedProducers {
    public enum Provider { CLAUDE, CODEX, GEMINI }

    /** Evidence measured independently by the supervisor. Hook text cannot supply these facts. */
    public enum Fact {
        HEARTBEAT(Signal.HEARTBEAT), ASSIGNED(Signal.ASSIGNED), UNASSIGNED(Signal.UNASSIGNED),
        PENDING(Signal.PENDING), CLEAR(Signal.CLEAR);

        final Signal signal;

        Fact(Signal signal) {
            this.signal = signal;
        }
    }

    public interface Launch extends AutoCloseable {
        String incarnation();
        Result submit(Position expected, Stamp stamp, String frame);
        Result observe(Position expected, Stamp stamp, String sessionId, Fact fact);
        @Override void close();
    }

    private final Bootstrap bootstrap;

    SupervisedProducers(Bootstrap bootstrap) {
        this.bootstrap = bootstrap;
    }

    /** Opt in one trusted source for a new launch. A read grant never creates a producer. */
    public Launch connect(Provider provider, Scope scope, Instant expires) {
        return bootstrap.supervisor().connect(provider, scope, expires);
    }

    public Position position(String grant) {
        return bootstrap.read(grant).position();
    }

    public KittyClaims.Link claim(String grant, KittyClaims.Work work, KittyClaims.Report report) {
        return bootstrap.supervisor().claim(grant, work, report);
    }

    public SpecKitLinks.Link task(String grant, SpecKitLinks.Task work, SpecKitLinks.Input input) {
        return bootstrap.supervisor().task(grant, work, input);
    }
}
