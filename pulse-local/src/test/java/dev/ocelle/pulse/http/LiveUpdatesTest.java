// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.http;

import static org.junit.jupiter.api.Assertions.*;

import dev.ocelle.pulse.application.Presence;
import dev.ocelle.pulse.domain.Observation;
import dev.ocelle.pulse.domain.Observation.Signal;
import dev.ocelle.pulse.domain.Session.Key;
import dev.ocelle.pulse.memory.MemoryStore;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.OptionalLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class LiveUpdatesTest {
    private static final String PROJECT = "demo";
    private static final String LAST = "Last-Event-ID";
    private static final String AUTH = "Authorization";
    private static final Instant NOW = Instant.EPOCH;
    private static final Instant DEADLINE = NOW.plusSeconds(5);
    private static final Instant EXPIRY = NOW.plusSeconds(60);
    private static final Pattern CURSOR = Pattern.compile("\"cursor\":\"([A-Za-z0-9_-]{43})\"");
    private static final String RETRY = "retry: 3000\n";
    private static final String IDLE = RETRY + ": current\n\n";
    private static final String CHANGED = RETRY + "event: presence.changed.v2\ndata: ";
    private final AtomicReference<Instant> clock = new AtomicReference<>(NOW);
    private final HttpClient client = HttpClient.newHttpClient();
    private volatile Presence presence = store();

    private static Presence store() {
        return new Presence(new MemoryStore(Duration.ofMinutes(1)));
    }

    private SnapshotServer start(String project) throws Exception {
        return new SnapshotServer((key, now) -> presence.snapshot(key, now), project, EXPIRY, clock::get);
    }

    @AfterEach
    void close() {
        client.close();
    }

    private void update(Signal signal) {
        var key = new Key(PROJECT, "runtime", "private-session", "incarnation");
        var position = presence.snapshot(PROJECT, NOW).position();
        var event = new Observation("source", signal.name(), OptionalLong.empty(), NOW, DEADLINE, signal);
        presence.observe(position, key, event, NOW);
    }

    private static HttpRequest.Builder request(SnapshotServer server, URI uri) {
        return HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(5)).header(AUTH, "Bearer " + server.token());
    }

    private static HttpRequest.Builder events(SnapshotServer server, String cursor) {
        return request(server, server.uri().resolve("/v2/presence/events")).header(LAST, cursor);
    }

    private String fetch(HttpRequest.Builder request, int status) throws IOException, InterruptedException {
        var response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(status, response.statusCode());
        assertEquals("no-store", response.headers().firstValue("Cache-Control").orElseThrow());
        if (status != 200) {
            assertTrue(response.body().isEmpty());
        } else if (response.uri().getPath().endsWith("/events")) {
            assertEquals("text/event-stream", response.headers().firstValue("Content-Type").orElseThrow());
            assertFalse(response.body().contains("private-session"));
        }
        return response.body();
    }

    private String snapshot(SnapshotServer server) throws IOException, InterruptedException {
        return fetch(request(server, server.uri()), 200);
    }

    private static String cursor(String body) {
        var matcher = CURSOR.matcher(body);
        assertTrue(matcher.find());
        return matcher.group(1);
    }

    @Test
    void twoUpdatesBeforeSubscriptionConvergeDespiteDuplicateDelivery() throws Exception {
        try (var server = start(PROJECT)) {
            var initial = cursor(snapshot(server));
            update(Signal.START);
            update(Signal.IDLE);
            var expected = CHANGED + Files.readString(Path.of("../contracts/events/v2/examples/changed.json")) + "\n";
            assertEquals(expected, fetch(events(server, initial), 200));
            var refreshed = snapshot(server);
            assertTrue(refreshed.contains("\"revision\":2"));
            assertTrue(refreshed.contains("\"activity\":\"idle\""));
            assertEquals(expected, fetch(events(server, initial), 200));
            assertEquals(refreshed, snapshot(server));
            assertEquals(IDLE, fetch(events(server, cursor(refreshed)), 200));
        }
    }

    @Test
    void anIdleReconnectDoesNotRefreshLiveness() throws Exception {
        try (var server = start(PROJECT)) {
            update(Signal.START);
            var initial = cursor(snapshot(server));
            clock.set(DEADLINE.minusNanos(1));
            assertEquals(IDLE, fetch(events(server, initial), 200));
            clock.set(DEADLINE);
            assertEquals(CHANGED + "{\"revision\":2}\n\n",
                    fetch(events(server, initial), 200));
            var expired = snapshot(server);
            assertTrue(expired.contains("\"liveness\":\"unknown\""));
            assertEquals(IDLE, fetch(events(server, cursor(expired)), 200));
        }
    }

    @Test
    void listenerAndScopeChecksApplyOnEveryReconnect() throws Exception {
        try (var server = start(PROJECT); var other = start("other")) {
            var initial = cursor(snapshot(server));
            var uri = events(server, initial).build().uri();
            fetch(HttpRequest.newBuilder(uri).header(LAST, initial), 401);
            fetch(request(other, uri).header(LAST, initial), 401);
            fetch(events(server, initial).header("X-Pulse-Project", "other"), 403);
            fetch(events(other, initial), 409);
            fetch(events(server, initial).header(LAST, initial), 409);
            fetch(request(server, uri), 409);
            fetch(events(server, "invalid"), 409);
            clock.set(EXPIRY);
            fetch(events(server, initial), 401);
        }
    }

    @Test
    void storeResetInvalidatesAnEqualRevision() throws Exception {
        try (var server = start(PROJECT)) {
            var previous = cursor(snapshot(server));
            presence = store();
            fetch(events(server, previous), 409);
            assertEquals(IDLE, fetch(events(server, cursor(snapshot(server))), 200));
        }
    }

    @Test
    void unreadResponseIsFiniteAndAGapRequiresResnapshot() throws Exception {
        try (var server = start(PROJECT)) {
            var initial = cursor(snapshot(server));
            update(Signal.START);
            var response = client.send(events(server, initial).build(), HttpResponse.BodyHandlers.ofInputStream());
            try (var unread = response.body()) {
                assertEquals(200, response.statusCode());
                assertTrue(response.headers().firstValueAsLong("Content-Length").orElseThrow() < 128);
                update(Signal.IDLE);
                update(Signal.CLEAR);
                fetch(events(server, initial), 409);
                var latest = snapshot(server);
                assertTrue(latest.contains("\"revision\":3"));
                assertEquals(IDLE, fetch(events(server, cursor(latest)), 200));
                assertEquals(CHANGED + "{\"revision\":1}\n\n",
                        new String(unread.readNBytes(128), java.nio.charset.StandardCharsets.UTF_8));
            }
        }
    }
}
