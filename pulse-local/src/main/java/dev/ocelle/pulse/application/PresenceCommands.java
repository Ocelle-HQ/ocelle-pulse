// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.application;

import dev.ocelle.pulse.domain.Observation;
import dev.ocelle.pulse.domain.Session.Key;
import java.time.Instant;

public interface PresenceCommands {
    /** Return a receipt only. An unchanged position denotes rejection. Query for current facts. */
    Snapshot.Position observe(Snapshot.Position expected, Key key, Observation event, Instant now);

    Snapshot expire(String project, Instant now);
}
