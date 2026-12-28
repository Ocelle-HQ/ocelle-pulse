// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.ingest;

import static dev.ocelle.pulse.ingest.LocalObservations.Result.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

import dev.ocelle.pulse.application.Presence;
import dev.ocelle.pulse.domain.Session;
import dev.ocelle.pulse.memory.MemoryStore;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;

@Isolated
class LocalObservationsTest {
    private static final String PROJECT = "1".repeat(32);
    private static final String PROVIDER = "2".repeat(32);
    private static final String SOURCE = "3".repeat(32);
    private static final Instant NOW = Instant.ofEpochMilli(1700000000000L);
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private final Presence presence = new Presence(new MemoryStore(Duration.ofMinutes(1)));
    private final LocalObservations.Scope scope = new LocalObservations.Scope(PROJECT, PROVIDER, SOURCE);
    private final LocalObservations.Binding binding = LocalObservations.open(presence, CLOCK, scope, NOW.plusSeconds(60));

    private static String fixture() throws IOException {
        return Files.readString(Path.of("../contracts/events/v1/examples/start.json"));
    }

    @Test
    void retryChangesOneSessionOnce() throws IOException {
        var before = presence.snapshot(PROJECT, NOW).position();
        var body = fixture().getBytes(UTF_8);
        var endpoint = binding.endpoint();
        assertEquals(COMMITTED, endpoint.submit(binding.permit(), before, body));
        assertEquals(CONFLICT, endpoint.submit(binding.permit(), before, body));
        var after = presence.snapshot(PROJECT, NOW);
        assertEquals(before.next(), after.position());
        assertEquals(UNCHANGED, endpoint.submit(binding.permit(), after.position(), body));
        assertEquals(after, presence.snapshot(PROJECT, NOW));
        var key = new Session.Key(PROJECT, PROVIDER, "4".repeat(32), "5".repeat(32));
        assertEquals(Session.Liveness.LIVE, after.sessions().get(key).liveness());
        assertEquals(Session.Liveness.UNKNOWN, presence.snapshot(PROJECT, NOW.plusSeconds(30)).sessions().get(key).liveness());
    }

    @Test
    void refusesAbsentForeignAndExpiredPermits() throws IOException {
        var before = presence.snapshot(PROJECT, NOW);
        var body = fixture().getBytes(UTF_8);
        var endpoint = binding.endpoint();
        var expired = LocalObservations.open(presence, CLOCK, scope, NOW);
        assertEquals(UNAUTHORIZED, endpoint.submit(null, before.position(), body));
        assertEquals(UNAUTHORIZED, endpoint.submit(expired.permit(), before.position(), body));
        assertEquals(UNAUTHORIZED, expired.endpoint().submit(expired.permit(), before.position(), body));
        assertEquals(REJECTED, endpoint.submit(binding.permit(), null, body));
        var foreign = presence.snapshot("a".repeat(32), NOW).position();
        assertEquals(REJECTED, endpoint.submit(binding.permit(), foreign, body));
        assertEquals(before, presence.snapshot(PROJECT, NOW));
    }

    @Test
    void scopeAndIdentifiersAreOpaque() throws IOException {
        var before = presence.snapshot(PROJECT, NOW);
        var invalid = fixture();
        for (String id : List.of(PROJECT, PROVIDER, SOURCE, "4".repeat(32), "5".repeat(32), "6".repeat(32))) {
            var replacement = invalid.replace(id, "SYNTHETIC_PRIVATE_MARKER/path");
            reject(replacement.getBytes(UTF_8));
        }
        for (String id : List.of(PROJECT, PROVIDER, SOURCE)) {
            reject(invalid.replace(id, "a".repeat(32)).getBytes(UTF_8));
        }
        assertThrows(IllegalArgumentException.class, () -> new LocalObservations.Scope(null, PROVIDER, SOURCE));
        assertThrows(IllegalArgumentException.class, () -> new LocalObservations.Scope(PROJECT, "bad", SOURCE));
        assertThrows(IllegalArgumentException.class, () -> new LocalObservations.Scope(PROJECT, PROVIDER, "/path"));
        assertEquals(before, presence.snapshot(PROJECT, NOW));
    }

    private void reject(byte[] input) {
        var position = presence.snapshot(PROJECT, NOW).position();
        assertEquals(REJECTED, binding.endpoint().submit(binding.permit(), position, input));
    }

    @Test
    void malformedOrUnsupportedEnvelopesNeverCommit() throws IOException {
        var original = fixture();
        var before = presence.snapshot(PROJECT, NOW);
        reject(null);
        reject(new byte[]{(byte) 0xc3, (byte) 0x28});
        for (var invalid : List.of("", "[]", "{}", "{", original + "{}",
                original.replace("{", "{\"version\":1,"),
                original.replace("\"version\": 1", "\"version\": 2"),
                original.replace("\"version\": 1", "\"version\": \"1\""),
                original.replace("\"version\": 1", "\"version\": 1.0"),
                original.replace("START", "UNSUPPORTED"),
                original.replace("\"START\"", "null"),
                original.replace("\"START\"", "{\"nested\":true}"),
                original.replace("\"observedAt\"", "\"expiresAt\""),
                original.replace("1700000000000", "1700000000001"),
                original.replace("1700000000000", "1699999939999"),
                original.replace("1700000000000", "-1"),
                original.replace("1700000000000", "253402300800000"),
                original.replace("\"sequence\": 1", "\"sequence\": -1"),
                original.replace("\"sequence\": 1", "\"sequence\": 9223372036854775808"))) {
            reject(invalid.getBytes(UTF_8));
        }
        assertEquals(before, presence.snapshot(PROJECT, NOW));
    }

    @Test
    void byteLimitIncludesWhitespaceAndAppliesBeforeParsing() throws IOException {
        var before = presence.snapshot(PROJECT, NOW);
        var input = fixture();
        var limit = input + " ".repeat(2048 - input.getBytes(UTF_8).length);
        reject((limit + " ").getBytes(UTF_8));
        assertEquals(before, presence.snapshot(PROJECT, NOW));
        assertEquals(COMMITTED, binding.endpoint().submit(binding.permit(), before.position(), limit.getBytes(UTF_8)));
    }

    @Test
    void unsequencedObservationAtOldestInstantCannotRefreshLiveness() throws IOException {
        var input = fixture().replace(",\n  \"sequence\": 1", "").replace("1700000000000", "1699999940000");
        var before = presence.snapshot(PROJECT, NOW).position();
        assertEquals(COMMITTED, binding.endpoint().submit(binding.permit(), before, input.getBytes(UTF_8)));
        var snapshot = presence.snapshot(PROJECT, NOW);
        assertEquals(Session.Liveness.UNKNOWN, snapshot.sessions().values().iterator().next().liveness());
    }

    @Test
    void privateMarkersNeverReachDiagnosticsOrPublishedState() throws IOException {
        var before = presence.snapshot(PROJECT, NOW);
        var marker = "SYNTHETIC_PRIVATE_MARKER";
        var rejected = Files.readAllBytes(Path.of("../contracts/events/v1/examples/rejected-private-field.json"));
        var out = System.out;
        var err = System.err;
        var bytes = new ByteArrayOutputStream();
        try (var capture = new PrintStream(bytes, true, UTF_8)) {
            System.setOut(capture);
            System.setErr(capture);
            reject(rejected);
            reject(fixture().replace("START", marker).getBytes(UTF_8));
            reject(("{\"" + marker + "\":").getBytes(UTF_8));
        } finally {
            System.setOut(out);
            System.setErr(err);
        }
        assertEquals("", bytes.toString(UTF_8));
        assertEquals(before, presence.snapshot(PROJECT, NOW));
        var input = fixture();
        assertEquals(COMMITTED, binding.endpoint().submit(binding.permit(), before.position(), input.getBytes(UTF_8)));
        var committed = presence.snapshot(PROJECT, NOW);
        assertFalse(committed.toString().contains(marker));
        reject(input.replace("START", "END").getBytes(UTF_8));
        assertEquals(committed, presence.snapshot(PROJECT, NOW));
    }
}
