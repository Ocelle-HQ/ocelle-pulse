// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.testing;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.core.StreamReadFeature;
import dev.ocelle.pulse.application.Presence;
import dev.ocelle.pulse.application.PresenceQueries;
import dev.ocelle.pulse.domain.Observation;
import dev.ocelle.pulse.domain.Observation.Signal;
import dev.ocelle.pulse.domain.Session.Key;
import dev.ocelle.pulse.memory.MemoryStore;
import java.io.IOException;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** Start a fresh listener backed by the supplied projection, scoped to one expiring grant. */
public abstract class PresenceHttpContract {
    private static final String PROJECT = "demo";
    private static final String SNAPSHOT = "/v2/presence";
    private static final String EVENTS = SNAPSHOT + "/events";
    private static final Pattern HANDLE = Pattern.compile("[A-Za-z0-9_-]{43}");
    private static final Instant NOW = Instant.EPOCH;
    private static final Instant EXPIRY = NOW.plusSeconds(60);
    private static final Duration TIMEOUT = Duration.ofSeconds(5);
    private static final JsonFactory JSON = JsonFactory.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build();

    protected interface Host extends AutoCloseable {
        int port();
        String token();

        /** Process hosts may write to their isolated store from the test process. */
        default void observe(Presence presence, Signal signal) {
            var event = new Observation("source", signal.name(), OptionalLong.empty(), NOW, EXPIRY, signal);
            presence.observe(presence.snapshot(PROJECT, NOW).position(),
                    new Key(PROJECT, "runtime", "session", "incarnation"), event, NOW);
        }

        default void invalidateGrant() {
            // In-process hosts already use the controlled clock. Child processes override this hook.
        }

        @Override void close();
    }

    protected abstract Host open(PresenceQueries queries, String project, Instant expiresAt,
                                 InstantSource clock) throws Exception;

    @Test
    public final void refreshesAfterChangeAndRecoversFromGap() throws Exception {
        var presence = new Presence(new MemoryStore(Duration.ofMinutes(1)));
        try (var host = open(presence, PROJECT, EXPIRY, InstantSource.fixed(NOW));
             var reader = new Reader(host)) {
            var initial = reader.snapshot(0);
            host.observe(presence, Signal.START);
            reader.frame(initial, "event: presence.changed.v2\ndata: {\"revision\":1}");
            var applied = reader.snapshot(1);
            host.observe(presence, Signal.IDLE);
            host.observe(presence, Signal.UNASSIGNED);
            host.observe(presence, Signal.CLEAR);
            reader.get(EVENTS, applied, host.token(), 409);
            reader.frame(reader.snapshot(4), ": current");
        }
    }

    @Test
    public final void rejectsUnknownPathsAndUnauthorizedReads() throws Exception {
        var clock = new AtomicReference<>(NOW);
        var presence = new Presence(new MemoryStore(Duration.ofMinutes(1)));
        try (var host = open(presence, PROJECT, EXPIRY, clock::get);
             var reader = new Reader(host)) {
            var cursor = reader.snapshot(0);
            reader.get("/v1/presence", null, host.token(), 404);
            reader.denied(cursor, null);
            reader.denied(cursor, "invalid");
            clock.set(EXPIRY);
            host.invalidateGrant();
            reader.denied(cursor, host.token());
        }
    }

    private static final class Reader implements AutoCloseable {
        private final Host host;
        private final HttpClient client = HttpClient.newBuilder().proxy(ProxySelector.of(null))
                .connectTimeout(TIMEOUT).build();

        Reader(Host host) {
            this.host = host;
        }

        void denied(String cursor, String token) throws Exception {
            get(SNAPSHOT, null, token, 401);
            get(EVENTS, cursor, token, 401);
        }

        String snapshot(int revision) throws Exception {
            return snapshotCursor(get(SNAPSHOT, null, host.token(), 200).body(), revision);
        }

        void frame(String cursor, String expected) throws Exception {
            var response = get(EVENTS, cursor, host.token(), 200);
            long length = response.headers().firstValueAsLong("Content-Length").orElseThrow();
            assertTrue(length < 128 && length == response.body().length());
            assertTrue(response.body().equals("retry: 3000\n" + expected + "\n\n"), "Invalid finite event");
        }

        HttpResponse<String> get(String path, String cursor, String token, int status) throws Exception {
            var uri = URI.create("http://127.0.0.1:" + host.port() + path);
            var request = HttpRequest.newBuilder(uri).timeout(TIMEOUT);
            if (token != null) {
                request.header("Authorization", "Bearer " + token);
            }
            if (cursor != null) {
                request.header("Last-Event-ID", cursor);
            }
            var response = client.sendAsync(request.build(), HttpResponse.BodyHandlers.ofString())
                    .get(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
            assertEquals(status, response.statusCode());
            header(response, "Cache-Control", "no-store");
            if (status == 200) {
                header(response, "Content-Type", EVENTS.equals(path) ? "text/event-stream" : "application/json");
            } else {
                assertTrue(response.body().isEmpty());
                if (status == 401) {
                    header(response, "WWW-Authenticate", "Bearer");
                }
            }
            return response;
        }

        private static void header(HttpResponse<?> response, String name, String expected) {
            assertTrue(response.headers().allValues(name).equals(List.of(expected)), name);
        }

        @Override
        public void close() {
            client.shutdownNow();
        }
    }

    /** Parse only the three known states. Never include a response or parser diagnostic in a failure. */
    protected static String snapshotCursor(String body, int revision) {
        try (var parser = JSON.createParser(body)) {
            expect(parser.nextToken() == JsonToken.START_OBJECT);
            String cursor = null;
            int fields = 0;
            while (parser.nextToken() == JsonToken.FIELD_NAME) {
                fields++;
                String key = parser.currentName();
                var type = parser.nextToken();
                switch (key) {
                    case "revision" -> expect(type == JsonToken.VALUE_NUMBER_INT && parser.getLongValue() == revision);
                    case "cursor" -> {
                        expect(type == JsonToken.VALUE_STRING && HANDLE.matcher(parser.getText()).matches());
                        cursor = parser.getText();
                    }
                    case "availableCount" -> expect(type == JsonToken.VALUE_NUMBER_INT
                            && parser.getLongValue() == (revision == 4 ? 1 : 0));
                    case "sessions" -> sessions(parser, revision);
                    default -> throw invalid();
                }
            }
            expect(fields == 4 && parser.currentToken() == JsonToken.END_OBJECT && parser.nextToken() == null);
            return cursor;
        } catch (IOException malformed) {
            throw invalid();
        }
    }

    private static void sessions(JsonParser parser, int revision) throws IOException {
        expect(parser.currentToken() == JsonToken.START_ARRAY);
        if (revision > 0) {
            expect(parser.nextToken() == JsonToken.START_OBJECT);
            var fields = new HashMap<String, String>();
            while (parser.nextToken() == JsonToken.FIELD_NAME) {
                String name = parser.currentName();
                expect(parser.nextToken() == JsonToken.VALUE_STRING);
                fields.put(name, parser.getText());
            }
            expect(parser.currentToken() == JsonToken.END_OBJECT);
            expect(HANDLE.matcher(fields.getOrDefault("sessionId", "")).matches());
            fields.remove("sessionId");
            expect(fields.equals(Map.of("liveness", "live", "activity", revision == 4 ? "idle" : "unknown",
                    "assignment", revision == 4 ? "unassigned" : "unknown",
                    "interaction", revision == 4 ? "clear" : "unknown")));
        }
        expect(parser.nextToken() == JsonToken.END_ARRAY);
    }

    private static void expect(boolean valid) {
        if (!valid) {
            throw invalid();
        }
    }

    private static AssertionError invalid() {
        return new AssertionError("Invalid v2 snapshot");
    }
}
