// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.application;

import java.time.Instant;

public interface PresenceQueries {
    Snapshot snapshot(String project, Instant now);
}
