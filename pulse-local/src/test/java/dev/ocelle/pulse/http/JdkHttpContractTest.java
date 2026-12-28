// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.http;

import static org.junit.jupiter.api.Assertions.*;

import dev.ocelle.pulse.application.PresenceQueries;
import java.time.Instant;
import java.time.InstantSource;
import dev.ocelle.pulse.testing.PresenceHttpContract;
import org.junit.jupiter.api.Test;

class JdkHttpContractTest extends PresenceHttpContract {
    @Test
    void rejectsUnexpectedFieldWithoutPrintingTheBody() {
        var payload = """
                {"revision":0,"cursor":"%s","availableCount":0,"sessions":[],"token":"sensitive-marker"}
                """.formatted("A".repeat(43));
        var error = assertThrows(AssertionError.class, () -> snapshotCursor(payload, 0));
        assertEquals("Invalid v2 snapshot", error.getMessage());
        assertNull(error.getCause());
    }

    @Override
    protected Host open(PresenceQueries queries, String project, Instant expiresAt,
                        InstantSource clock) throws Exception {
        var listener = new SnapshotServer(queries, project, expiresAt, clock);
        return new Host() {
            @Override public int port() { return listener.uri().getPort(); }
            @Override public String token() { return listener.token(); }
            @Override public void close() { listener.close(); }
        };
    }
}
