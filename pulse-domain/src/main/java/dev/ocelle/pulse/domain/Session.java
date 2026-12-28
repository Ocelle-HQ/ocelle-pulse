// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.domain;

import java.time.Instant;
import java.util.Objects;

/** A session observation is valid up to, but excluding, its expiry. */
public record Session(Activity activity, boolean assigned, Instant expiresAt) {
    public enum Activity { IDLE, BUSY, WAITING_FOR_PERMISSION, UNKNOWN, ENDED }

    public Session {
        Objects.requireNonNull(activity);
        Objects.requireNonNull(expiresAt);
    }

    public boolean availableAt(Instant instant) {
        return activity == Activity.IDLE && !assigned && instant.isBefore(expiresAt);
    }
}
