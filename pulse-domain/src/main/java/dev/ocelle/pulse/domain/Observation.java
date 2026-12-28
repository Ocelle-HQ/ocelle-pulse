// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.OptionalLong;

/** One source reports one fact. Event identifiers are unique within that source and session. */
public record Observation(String source, String eventId, OptionalLong sequence,
                          Instant observedAt, Instant expiresAt, Signal signal) {
    public enum Signal {
        START(Session.Liveness.LIVE), HEARTBEAT(Session.Liveness.LIVE), END(Session.Liveness.ENDED),
        IDLE(Session.Activity.IDLE), BUSY(Session.Activity.BUSY),
        ASSIGNED(Session.Assignment.ASSIGNED), UNASSIGNED(Session.Assignment.UNASSIGNED),
        CLEAR(Session.Interaction.CLEAR), PENDING(Session.Interaction.PENDING);

        final Enum<?> fact;

        Signal(Enum<?> fact) {
            this.fact = fact;
        }
    }

    public Observation {
        Session.requireIdentifier(source);
        Session.requireIdentifier(eventId);
        Objects.requireNonNull(signal);
        if (sequence.orElse(0) < 0 || !observedAt.isBefore(expiresAt)) {
            throw new IllegalArgumentException("Invalid observation sequence or expiry");
        }
    }

    int orderAgainst(Observation previous) {
        return sequence.isPresent()
                ? Long.compare(sequence.getAsLong(), previous.sequence.orElseThrow())
                : observedAt.compareTo(previous.observedAt);
    }
}
