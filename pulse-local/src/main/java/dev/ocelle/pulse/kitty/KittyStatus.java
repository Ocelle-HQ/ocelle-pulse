// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.kitty;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.core.StreamReadFeature;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** Project the supported CLI response without storing free text or runtime process metadata. */
enum KittyStatus {
    ACTIVE, INACTIVE, STALE;

    private static final JsonFactory JSON = JsonFactory.builder()
            .disable(JsonFactory.Feature.CANONICALIZE_FIELD_NAMES)
            .disable(JsonFactory.Feature.USE_THREAD_LOCAL_FOR_BUFFER_RECYCLING)
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .build();

    static KittyStatus read(String wp, String slug, String version, byte[] json) {
        if (!"3.2.7".equals(version) || json == null || json.length > 262144) {
            return INACTIVE;
        }
        try (var parser = JSON.createParser(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(json)).toString())) {
            return board(parser, wp, slug);
        } catch (IOException invalid) {
            // Diagnostics may include mission content.
            return INACTIVE;
        }
    }

    private static KittyStatus board(JsonParser parser, String wp, String slug) throws IOException {
        expect(parser.nextToken(), JsonToken.START_OBJECT);
        String mission = "";
        int total = -1;
        Map<String, KittyStatus> packages = new HashMap<>();
        while (parser.nextToken() == JsonToken.FIELD_NAME) {
            var name = parser.currentName();
            var value = parser.nextToken();
            switch (name) {
                case "mission_slug" -> mission = text(parser);
                case "total_wps" -> {
                    expect(value, JsonToken.VALUE_NUMBER_INT);
                    total = parser.getIntValue();
                }
                case "work_packages" -> {
                    expect(value, JsonToken.START_ARRAY);
                    while (parser.nextToken() != JsonToken.END_ARRAY) {
                        row(parser, packages);
                    }
                }
                default -> parser.skipChildren();
            }
        }
        expect(parser.currentToken(), JsonToken.END_OBJECT);
        expect(parser.nextToken(), null);
        if (mission.isBlank() || !mission.equals(slug) || packages.size() != total) {
            return INACTIVE;
        }
        return packages.getOrDefault(wp, INACTIVE);
    }

    private static void row(JsonParser parser, Map<String, KittyStatus> packages) throws IOException {
        expect(parser.currentToken(), JsonToken.START_OBJECT);
        String id = "";
        String lane = "";
        boolean holder = false;
        boolean fresh = false;
        boolean clear = false;
        while (parser.nextToken() == JsonToken.FIELD_NAME) {
            String name = parser.currentName();
            var value = parser.nextToken();
            switch (name) {
                case "id" -> id = text(parser);
                case "lane" -> lane = text(parser);
                case "agent" -> holder = !text(parser).isBlank();
                case "is_stale" -> clear = value == JsonToken.VALUE_FALSE;
                case "stale" -> fresh = fresh(parser);
                default -> parser.skipChildren();
            }
        }
        if (id.isBlank() || packages.containsKey(id)) {
            throw new IOException("Missing or repeated work package");
        }
        var status = INACTIVE;
        if ("in_progress".equals(lane) && holder) {
            status = fresh && clear ? ACTIVE : STALE;
        }
        packages.put(id, status);
    }

    private static boolean fresh(JsonParser parser) throws IOException {
        expect(parser.currentToken(), JsonToken.START_OBJECT);
        boolean fresh = false;
        while (parser.nextToken() == JsonToken.FIELD_NAME) {
            var name = parser.currentName();
            parser.nextToken();
            if ("status".equals(name)) {
                fresh = "fresh".equals(text(parser));
            } else {
                parser.skipChildren();
            }
        }
        return fresh;
    }

    private static String text(JsonParser parser) throws IOException {
        expect(parser.currentToken(), JsonToken.VALUE_STRING);
        return parser.getText();
    }

    private static void expect(JsonToken actual, JsonToken expected) throws IOException {
        if (actual != expected) {
            throw new IOException("Invalid status");
        }
    }
}
