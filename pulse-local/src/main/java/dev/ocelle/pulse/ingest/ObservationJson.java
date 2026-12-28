// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.ingest;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.core.StreamReadFeature;
import dev.ocelle.pulse.domain.Observation;
import dev.ocelle.pulse.domain.Session.Key;
import dev.ocelle.pulse.ingest.LocalObservations.Scope;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.OptionalLong;
import java.util.regex.Pattern;

/** Only typed values that passed the v1 allowlist leave this decoder. */
record ObservationJson(Key key, Observation observation) {
    private static final Pattern IDENTIFIER = Pattern.compile("[0-9a-f]{32}");
    private static final int MAX_BYTES = 2048;
    private static final JsonFactory JSON = JsonFactory.builder()
            .disable(JsonFactory.Feature.CANONICALIZE_FIELD_NAMES)
            .disable(JsonFactory.Feature.USE_THREAD_LOCAL_FOR_BUFFER_RECYCLING)
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .build();

    static String identifier(String value) {
        require(value != null && IDENTIFIER.matcher(value).matches());
        return value;
    }

    private static void require(boolean valid) {
        if (!valid) {
            throw new IllegalArgumentException("Invalid observation");
        }
    }

    static ObservationJson decode(byte[] payload, Scope scope, Instant now) throws IOException {
        require(payload != null && payload.length <= MAX_BYTES);
        var text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(payload)).toString();
        try (var parser = JSON.createParser(text)) {
            var fields = readFields(parser);
            require("1".equals(fields.get("version")));
            require(scope.project().equals(fields.get("project")));
            require(scope.provider().equals(fields.get("provider")));
            require(scope.source().equals(fields.get("source")));
            var key = new Key(scope.project(), scope.provider(),
                    identifier(fields.get("sessionId")), identifier(fields.get("incarnation")));
            return new ObservationJson(key, observation(fields, scope, now));
        }
    }

    private static Map<String, String> readFields(JsonParser parser) throws IOException {
        require(parser.nextToken() == JsonToken.START_OBJECT);
        Map<String, String> fields = new HashMap<>();
        while (parser.nextToken() == JsonToken.FIELD_NAME) {
            String name = parser.currentName();
            var expected = switch (name) {
                case "version", "observedAt", "sequence" -> JsonToken.VALUE_NUMBER_INT;
                case "project", "provider", "source", "sessionId", "incarnation", "eventId", "signal" ->
                        JsonToken.VALUE_STRING;
                default -> throw new IllegalArgumentException("Unknown observation field");
            };
            require(parser.nextToken() == expected);
            fields.put(name, parser.getText());
        }
        require(parser.currentToken() == JsonToken.END_OBJECT && parser.nextToken() == null);
        return fields;
    }

    private static Observation observation(Map<String, String> fields, Scope scope, Instant now) {
        var millis = Long.parseLong(fields.get("observedAt"));
        require(millis >= 0 && millis <= 253402300799999L);
        var observed = Instant.ofEpochMilli(millis);
        require(!observed.isAfter(now) && Duration.between(observed, now).compareTo(Duration.ofMinutes(1)) <= 0);
        var sequence = fields.containsKey("sequence")
                ? OptionalLong.of(Long.parseLong(fields.get("sequence"))) : OptionalLong.empty();
        var signal = Observation.Signal.valueOf(fields.getOrDefault("signal", ""));
        return new Observation(scope.source(), identifier(fields.get("eventId")), sequence,
                observed, observed.plusSeconds(30), signal);
    }
}
