// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class BootstrapTest {
    @Test
    void freshHostsStartEmptyAndDoNotShareAStore() {
        var first = Bootstrap.queries();
        var second = Bootstrap.queries();
        var empty = first.snapshot("bootstrap", Instant.EPOCH);
        assertEquals(0, empty.availableCount());
        assertNotEquals(empty.position(), second.snapshot("bootstrap", Instant.EPOCH).position());
        var host = new Bootstrap(first);
        host.start(java.util.Map.of(), () -> Instant.EPOCH);
        host.stop();
    }
}
