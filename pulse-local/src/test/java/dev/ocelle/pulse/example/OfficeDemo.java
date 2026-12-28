// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.example;

import dev.ocelle.pulse.application.Presence;
import dev.ocelle.pulse.domain.Observation;
import dev.ocelle.pulse.domain.Observation.Signal;
import dev.ocelle.pulse.domain.Session.Key;
import dev.ocelle.pulse.example.OfficeClient.Frame;
import dev.ocelle.pulse.example.OfficeClient.State;
import dev.ocelle.pulse.example.OfficeClient.View;
import dev.ocelle.pulse.http.SnapshotServer;
import dev.ocelle.pulse.kitty.KittyClaims;
import dev.ocelle.pulse.memory.MemoryStore;
import dev.ocelle.pulse.speckit.SpecKitLinks;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalLong;

/** Synthetic host for the office client. Only the host holds session keys and read permits. */
public final class OfficeDemo {
    private static final String PROJECT = "a".repeat(32);
    private static final Instant LIMIT = Instant.EPOCH.plusSeconds(60);
    private static final Path FIXTURES = Path.of("..", "contracts", "fixtures");
    private final Presence presence = new Presence(new MemoryStore(Duration.ofMinutes(1)));
    private volatile Instant now = Instant.EPOCH;
    private long sequence;

    private OfficeDemo() {}

    record Run(List<Frame> frames, View fresh, List<String> links) {}

    public static void main(String[] args) throws Exception {
        var result = run();
        result.links().forEach(System.out::println);
        System.out.println("response   rev  busy  idle  waiting  unknown  ended  available");
        for (var frame : result.frames()) {
            var v = frame.view();
            System.out.printf(Locale.ROOT, "%-10s %3d %5d %5d %8d %8d %6d %10d%n",
                    frame.reason(), v.revision(), v.count(State.BUSY), v.count(State.IDLE),
                    v.count(State.WAITING), v.count(State.UNKNOWN), v.count(State.ENDED), v.available());
        }
    }

    static Run run() throws IOException, InterruptedException, GeneralSecurityException {
        return new OfficeDemo().follow();
    }

    private Run follow() throws IOException, InterruptedException, GeneralSecurityException {
        try (var server = new SnapshotServer(presence, PROJECT, LIMIT, () -> now);
             var client = new OfficeClient(server.uri(), server.token())) {
            if (!client.snapshot().sessions().isEmpty()) {
                throw new IllegalStateException("Expected a fresh office");
            }
            for (int desk = 1; desk <= 10; desk++) {
                emit(desk, Signal.START, desk <= 6 ? Signal.BUSY : Signal.IDLE);
                if (desk > 6) {
                    emit(desk, Signal.UNASSIGNED, Signal.CLEAR);
                }
            }
            var frames = new ArrayList<Frame>();
            frames.add(new Frame("snapshot", client.snapshot()));
            var links = workLinks();
            for (var signal : List.of(Signal.BUSY, Signal.IDLE)) {
                now = now.plusSeconds(3);
                for (int desk = 7; desk <= 10; desk++) {
                    emit(desk, signal);
                }
                frames.add(client.reconnect(frames.getLast().view()));
            }
            // No subscription during sleep. Desk ten's liveness expires without another observation.
            now = now.plusSeconds(6);
            frames.add(client.reconnect(frames.getLast().view()));
            var fresh = client.snapshot();
            now = now.plusSeconds(3);
            emit(9, Signal.PENDING);
            emit(6, Signal.END);
            frames.add(client.reconnect(frames.getLast().view()));
            now = now.plusSeconds(3);
            frames.add(client.reconnect(frames.getLast().view()));
            return new Run(List.copyOf(frames), fresh, links);
        }
    }

    private static Key desk(int number) {
        return new Key(PROJECT, "b".repeat(32), "%032x".formatted(number), "c".repeat(32));
    }

    private void emit(int number, Signal... signals) {
        var expected = presence.snapshot(PROJECT, now).position();
        for (var signal : signals) {
            var deadline = number == 10 && signal == Signal.START ? Instant.EPOCH.plusSeconds(12) : LIMIT;
            var event = new Observation("runtime", "%032x".formatted(++sequence), OptionalLong.of(sequence),
                    now, deadline, signal);
            expected = presence.observe(expected, desk(number), event, now);
        }
    }

    private List<String> workLinks() throws IOException {
        var wp = new KittyClaims.Work(PROJECT, "d".repeat(32), "WP01");
        var claim = new KittyClaims.Claim(wp, desk(1), now, LIMIT);
        var board = KittyClaims.Report.read(wp, "example-01ABCDE1", "3.2.7",
                Files.readAllBytes(FIXTURES.resolve("kitty/current.json")), now, List.of(claim));
        var kitty = KittyClaims.open(PROJECT, LIMIT, () -> now, presence, request -> board);
        var task = new SpecKitLinks.Task(PROJECT, "e".repeat(32), "T001");
        var evidence = new SpecKitLinks.Evidence(task, desk(2), now, LIMIT);
        var feature = new SpecKitLinks.Input(task, now, "1.5.1",
                Files.readAllBytes(FIXTURES.resolve("speckit/generated.md")), List.of(evidence));
        var kit = SpecKitLinks.open(PROJECT, LIMIT, () -> now, presence, request -> feature);
        var first = kitty.endpoint().query(kitty.permit(), wp).session().orElseThrow();
        var second = kit.query().resolve(kit.permit(), task).session().orElseThrow();
        var labels = Map.of(desk(1), 1, desk(2), 2);
        return List.of("Spec Kitty " + wp.wp() + " → desk " + labels.get(first),
                "Spec Kit " + task.id() + " → desk " + labels.get(second));
    }
}
