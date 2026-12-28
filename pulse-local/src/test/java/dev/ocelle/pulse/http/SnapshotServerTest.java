// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.http;

import static org.junit.jupiter.api.Assertions.*;

import dev.ocelle.pulse.application.Presence;
import dev.ocelle.pulse.application.Snapshot;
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
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class SnapshotServerTest {
    private static final String PROJECT = "demo";
    private static final String PRIVATE = "synthetic-private-marker";
    private static final Instant NOW = Instant.EPOCH;
    private static final Instant LIMIT = NOW.plusSeconds(10);
    private static final Instant EXPIRY = NOW.plusSeconds(60);
    private static final String SCOPE = "X-Pulse-Project";
    private static final String AUTH = "Authorization";
    private final AtomicReference<Instant> clock = new AtomicReference<>(NOW);
    private final HttpClient client = HttpClient.newHttpClient();
    private final Presence presence = new Presence(new MemoryStore(Duration.ofMinutes(1)));

    @AfterEach
    void close() {
        client.close();
    }

    private static HttpRequest.Builder request(SnapshotServer server) {
        return HttpRequest.newBuilder(server.uri()).header(AUTH, "Bearer " + server.token());
    }

    private String send(HttpRequest.Builder request, int status) throws IOException, InterruptedException {
        var response = client.send(request.timeout(Duration.ofSeconds(5)).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(status, response.statusCode());
        var headers = response.headers();
        assertEquals("no-store", headers.firstValue("Cache-Control").orElseThrow());
        if (status == 200) {
            assertEquals("application/json", headers.firstValue("Content-Type").orElseThrow());
        } else {
            assertTrue(response.body().isEmpty());
        }
        if (status == 401) {
            assertEquals("Bearer", headers.firstValue("WWW-Authenticate").orElseThrow());
        }
        assertFalse(response.body().contains(PRIVATE));
        return response.body();
    }

    private void observe(String project, String incarnation, Signal... signals) {
        var key = new Key(project, PRIVATE, PRIVATE, incarnation);
        var position = presence.snapshot(project, NOW).position();
        for (Signal signal : signals) {
            var observation = new Observation(PRIVATE, signal.name(), OptionalLong.empty(), NOW, LIMIT, signal);
            position = presence.observe(position, key, observation, NOW);
        }
    }

    @Test
    void realSnapshotsFollowTheCommittedProjectAndExpireInSilence() throws Exception {
        observe("other", "a", Signal.START);
        try (var server = new SnapshotServer(presence, PROJECT, EXPIRY, clock::get)) {
            assertEquals("127.0.0.1", server.uri().getHost());
            var empty = send(request(server), 200);
            assertTrue(empty.contains("\"revision\":0"));
            assertTrue(empty.contains("\"sessions\":[]"));
            observe(PROJECT, "a", Signal.START, Signal.IDLE, Signal.UNASSIGNED, Signal.CLEAR);
            observe(PROJECT, "b", Signal.START);
            var active = send(request(server).header(SCOPE, PROJECT), 200);
            assertEquals(active, send(request(server), 200));
            assertTrue(active.contains("\"revision\":5"));
            assertTrue(active.contains("\"availableCount\":1"));
            assertFalse(active.contains(server.token()));
            clock.set(LIMIT);
            var expired = send(request(server), 200);
            assertTrue(expired.contains("\"revision\":6"));
            assertTrue(expired.contains("\"availableCount\":0"));
            var directory = Files.createDirectories(Path.of("build", "snapshot-contract"));
            Files.write(directory.resolve("responses.jsonl"), List.of(empty, active, expired));
        }
    }

    @Test
    void deniedRequestsNeverReachTheQuery() throws Exception {
        try (var server = new SnapshotServer((project, at) -> fail("Query called"), PROJECT, EXPIRY, clock::get)) {
            send(HttpRequest.newBuilder(server.uri()), 401);
            send(HttpRequest.newBuilder(server.uri()).header(AUTH, "Bearer invalid"), 401);
            send(HttpRequest.newBuilder(server.uri()).header(AUTH, "Basic wrong-scheme"), 401);
            send(request(server).header(AUTH, "Bearer duplicate"), 401);
            send(request(server).header(SCOPE, PRIVATE), 403);
            send(request(server).header(SCOPE, PROJECT).header(SCOPE, PROJECT), 403);
            send(request(server).POST(HttpRequest.BodyPublishers.noBody()), 405);
            for (String suffix : List.of("/extra", "?project=other")) {
                send(HttpRequest.newBuilder(URI.create(server.uri() + suffix))
                        .header(AUTH, "Bearer " + server.token()), 404);
            }
            clock.set(EXPIRY);
            send(request(server), 401);
        }
    }

    @Test
    void grantMustStillBeValidAtResponseTime() throws Exception {
        try (var server = new SnapshotServer((project, at) -> {
            clock.set(EXPIRY);
            return presence.snapshot(project, at);
        }, PROJECT, EXPIRY, clock::get)) {
            send(request(server), 401);
        }
    }

    @Test
    void failsClosedOnQueryErrorsAndIncorrectScope() throws Exception {
        var foreign = new Snapshot(new Snapshot.Position("other", UUID.randomUUID(), 0), Map.of());
        try (var server = new SnapshotServer((project, at) -> foreign, PROJECT, EXPIRY, clock::get)) {
            send(request(server), 403);
        }
        try (var server = new SnapshotServer((project, at) -> {
            throw new IllegalStateException(PRIVATE);
        }, PROJECT, EXPIRY, clock::get)) {
            send(request(server), 503);
        }
    }

    @Test
    void cursorIsBoundToProjectGenerationAndRevision() throws Exception {
        var json = new SnapshotJson();
        var position = new Snapshot.Position(PROJECT, UUID.randomUUID(), 0);
        var cursor = json.cursor(position);
        assertEquals(cursor, json.cursor(position));
        assertNotEquals(cursor, json.cursor(position.next()));
        assertNotEquals(cursor, json.cursor(new Snapshot.Position(PROJECT, UUID.randomUUID(), 0)));
        assertNotEquals(cursor, json.cursor(new Snapshot.Position("other", position.generation(), 0)));
    }
}
