// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.example;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.core.StreamReadFeature;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

/** Client for Pulse's finite v2 event frames. No workflow or storage dependencies. */
final class OfficeClient implements AutoCloseable {
    enum State { BUSY, IDLE, WAITING, UNKNOWN, ENDED }

    record View(long revision, String cursor, long available, Map<String, State> sessions) {
        long count(State state) {
            return sessions.values().stream().filter(value -> value == state).count();
        }
    }

    record Frame(String reason, View view) {}

    private static final JsonFactory JSON = JsonFactory.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build();
    private final HttpClient http = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build();
    private final URI endpoint;
    private final String grant;

    OfficeClient(URI endpoint, String grant) {
        this.endpoint = endpoint;
        this.grant = grant;
    }

    private HttpRequest.Builder request(URI uri) {
        return HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(5)).header("Authorization", "Bearer " + grant);
    }

    View snapshot() throws IOException, InterruptedException {
        var response = http.send(request(endpoint).build(), HttpResponse.BodyHandlers.ofString());
        require(response.statusCode() == 200);
        return decode(response.body());
    }

    Frame reconnect(View applied) throws IOException, InterruptedException {
        var get = request(endpoint.resolve("/v2/presence/events")).header("Last-Event-ID", applied.cursor()).build();
        var response = http.send(get, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() == 409) {
            return new Frame("gap", snapshot());
        }
        require(response.statusCode() == 200);
        long announced = revision(response.body());
        if (announced <= applied.revision()) {
            return new Frame("current", applied);
        }
        return new Frame("changed", snapshot());
    }

    // The local contract specifies one comment or one revision-only event per response.
    private static long revision(String frame) throws IOException {
        var lines = frame.lines().toList();
        require(lines.size() >= 3 && frame.endsWith("\n\n") && lines.getFirst().equals("retry: 3000"));
        if (lines.size() == 3 && lines.get(1).equals(": current")) {
            return -1;
        }
        require(lines.size() == 4 && lines.get(1).equals("event: presence.changed.v2") && lines.get(2).startsWith("data: "));
        try (var parser = JSON.createParser(lines.get(2).substring(6))) {
            require(parser.nextToken() == JsonToken.START_OBJECT && "revision".equals(parser.nextFieldName()));
            require(parser.nextToken() == JsonToken.VALUE_NUMBER_INT);
            long value = parser.getLongValue();
            require(value > 0 && parser.nextToken() == JsonToken.END_OBJECT && parser.nextToken() == null);
            return value;
        }
    }

    static View decode(String body) throws IOException {
        try (var parser = JSON.createParser(body)) {
            require(parser.nextToken() == JsonToken.START_OBJECT);
            long revision = -1;
            long available = -1;
            String cursor = null;
            Map<String, State> sessions = null;
            while (parser.nextToken() == JsonToken.FIELD_NAME) {
                String name = parser.currentName();
                parser.nextToken();
                switch (name) {
                    case "revision" -> revision = parser.getLongValue();
                    case "availableCount" -> available = parser.getLongValue();
                    case "cursor" -> cursor = parser.getValueAsString();
                    case "sessions" -> sessions = sessions(parser);
                    default -> parser.skipChildren();
                }
            }
            require(parser.currentToken() == JsonToken.END_OBJECT && parser.nextToken() == null);
            require(sessions != null && cursor != null && revision >= 0 && available >= 0 && available <= sessions.size());
            return new View(revision, cursor, available, sessions);
        }
    }

    private static Map<String, State> sessions(JsonParser parser) throws IOException {
        require(parser.currentToken() == JsonToken.START_ARRAY);
        Map<String, State> result = new HashMap<>();
        while (parser.nextToken() != JsonToken.END_ARRAY) {
            require(parser.currentToken() == JsonToken.START_OBJECT);
            Map<String, String> row = new HashMap<>();
            while (parser.nextToken() == JsonToken.FIELD_NAME) {
                var field = parser.currentName();
                require(parser.nextToken() == JsonToken.VALUE_STRING);
                row.put(field, parser.getText());
            }
            var id = row.get("sessionId");
            require(id != null && result.putIfAbsent(id, state(row)) == null);
        }
        return Map.copyOf(result);
    }

    private static State state(Map<String, String> row) {
        return switch (row.getOrDefault("liveness", "unknown")) {
            case "ended" -> State.ENDED;
            case "live" -> {
                if ("pending".equals(row.get("interaction"))) {
                    yield State.WAITING;
                }
                yield switch (row.getOrDefault("activity", "unknown")) {
                    case "busy" -> State.BUSY;
                    case "idle" -> State.IDLE;
                    default -> State.UNKNOWN;
                };
            }
            default -> State.UNKNOWN;
        };
    }

    private static void require(boolean valid) throws IOException {
        if (!valid) {
            throw new IOException("Unexpected Pulse response");
        }
    }

    @Override
    public void close() {
        http.close();
    }
}
