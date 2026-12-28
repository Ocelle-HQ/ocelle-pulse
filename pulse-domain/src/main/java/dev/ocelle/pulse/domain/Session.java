// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.domain;

import java.util.Objects;

/** The independently observed facts for one incarnation at one instant. */
public record Session(Liveness liveness, Activity activity, Assignment assignment, Interaction interaction) {
    public enum Liveness { LIVE, UNKNOWN, ENDED }
    public enum Activity { IDLE, BUSY, UNKNOWN }
    public enum Assignment { ASSIGNED, UNASSIGNED, UNKNOWN }
    public enum Interaction { CLEAR, PENDING, UNKNOWN }

    public record Key(String project, String provider, String sessionId, String incarnation) {
        public Key {
            requireIdentifier(project);
            requireIdentifier(provider);
            requireIdentifier(sessionId);
            requireIdentifier(incarnation);
        }
    }

    static void requireIdentifier(String value) {
        if (value.isBlank()) {
            throw new IllegalArgumentException("Expected a nonblank identifier");
        }
    }

    public Session {
        Objects.requireNonNull(liveness);
        Objects.requireNonNull(activity);
        Objects.requireNonNull(assignment);
        Objects.requireNonNull(interaction);
    }

    public boolean available() {
        return liveness == Liveness.LIVE && activity == Activity.IDLE
                && assignment == Assignment.UNASSIGNED && interaction == Interaction.CLEAR;
    }
}
