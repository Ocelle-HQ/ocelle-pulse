// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.application;

import dev.ocelle.pulse.domain.Sessions;
import java.time.Instant;
import java.util.function.Predicate;

/** Atomic operations per project. Supply nondecreasing evaluation times, including on reads. */
public interface PresenceStore {
    /**
     * Check the complete position and run a non-reentrant change on isolated sessions.
     * Publish evidence, projection and next revision together only if the change returns true.
     * False returns the prior committed snapshot. Exceptions abort with no publication.
     * @throws java.util.ConcurrentModificationException if the expected position is obsolete
     */
    Snapshot commit(Snapshot.Position expected, Instant now, Predicate<Sessions> change);

    /** Reevaluate deadlines and advance one revision only if the projection changes. */
    Snapshot reconcile(String project, Instant now);
}
