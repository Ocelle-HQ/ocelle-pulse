// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.application;

import dev.ocelle.pulse.domain.Observation;
import dev.ocelle.pulse.domain.Session.Key;
import java.time.Instant;

/** Application handlers. The caller supplies the authorized project and evaluation time. */
public final class Presence implements PresenceCommands, PresenceQueries {
    private final PresenceStore store;

    public Presence(PresenceStore store) {
        this.store = store;
    }

    @Override
    public Snapshot.Position observe(Snapshot.Position expected, Key key, Observation event, Instant now) {
        if (!key.project().equals(expected.project())) {
            throw new IllegalArgumentException("Unexpected project");
        }
        return store.commit(expected, now, candidate -> candidate.observe(key, event, now)).position();
    }

    @Override
    public Snapshot expire(String project, Instant now) {
        return store.reconcile(project, now);
    }

    @Override
    public Snapshot snapshot(String project, Instant now) {
        return expire(project, now);
    }
}
