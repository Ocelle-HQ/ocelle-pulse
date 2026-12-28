// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.example;

import static org.junit.jupiter.api.Assertions.*;

import dev.ocelle.pulse.example.OfficeClient.State;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;

class OfficeDemoTest {
    @Test
    void reconnectsWithoutInventingCapacityOrDuplicatingTheRoster() throws Exception {
        var run = OfficeDemo.run();
        var frames = run.frames();
        var views = frames.stream().map(OfficeClient.Frame::view).toList();
        assertEquals(List.of("snapshot", "gap", "gap", "changed", "changed", "current"),
                frames.stream().map(OfficeClient.Frame::reason).toList());
        assertEquals(List.of(6L, 10L, 6L, 6L, 5L, 5L), views.stream().map(v -> v.count(State.BUSY)).toList());
        assertEquals(List.of(4L, 0L, 4L, 3L, 2L, 2L), views.stream().map(OfficeClient.View::available).toList());
        var ids = views.getFirst().sessions().keySet();
        assertEquals(10, ids.size());
        for (var view : views) {
            assertEquals(ids, view.sessions().keySet());
        }
        var reconnected = views.get(3);
        assertEquals(1, reconnected.count(State.UNKNOWN));
        assertEquals(views.get(2).revision() + 1, reconnected.revision());
        assertEquals(run.fresh(), reconnected);
        var last = views.getLast();
        assertEquals(2, last.count(State.IDLE));
        assertEquals(1, last.count(State.WAITING));
        assertEquals(1, last.count(State.ENDED));
        assertEquals(1, last.count(State.UNKNOWN));
        assertEquals(views.get(4), last);
        assertEquals(List.of("Spec Kitty WP01 → desk 1", "Spec Kit T001 → desk 2"), run.links());
    }

    @Test
    void rejectsMissingRostersAndDuplicateHandles() {
        var missing = """
                {"revision":1,"cursor":"opaque","availableCount":0}
                """;
        var duplicate = """
                {"revision":1,"cursor":"opaque","availableCount":0,
                 "sessions":[{"sessionId":"a"},{"sessionId":"a"}]}
                """;
        assertThrows(IOException.class, () -> OfficeClient.decode(missing));
        assertThrows(IOException.class, () -> OfficeClient.decode(duplicate));
    }
}
