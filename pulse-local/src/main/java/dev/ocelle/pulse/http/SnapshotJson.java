// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.http;

import dev.ocelle.pulse.application.Snapshot;
import dev.ocelle.pulse.domain.Session;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Collectors;
import javax.crypto.KeyGenerator;
import javax.crypto.Mac;
import javax.crypto.SecretKey;

/** Only decimal counts, enum literals and base64url handles can enter the wire format. */
public final class SnapshotJson {
    private static final int CATCH_UP = 2;
    private static final String RETRY = "retry: 3000\n";
    private static final String ALGORITHM = "HmacSHA256";
    private final SecretKey key;

    public SnapshotJson() throws GeneralSecurityException {
        key = KeyGenerator.getInstance(ALGORITHM).generateKey();
    }

    private String handle(String... parts) {
        try {
            var mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            for (String part : parts) {
                byte[] bytes = part.getBytes(StandardCharsets.UTF_8);
                mac.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
                mac.update(bytes);
            }
            return Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal());
        } catch (GeneralSecurityException unavailable) {
            throw new IllegalStateException("Cannot create opaque handles", unavailable);
        }
    }

    String cursor(Snapshot.Position position) {
        return handle("cursor", position.project(), position.generation().toString(),
                Long.toString(position.revision()));
    }

    /** One finite response per request. Recompute recent handles without a replay buffer. */
    public Optional<byte[]> event(Snapshot.Position current, List<String> supplied) {
        if (supplied.size() != 1) {
            return Optional.empty();
        }
        long oldest = Math.max(0, current.revision() - CATCH_UP);
        for (long revision = current.revision(); revision >= oldest; revision--) {
            var candidate = new Snapshot.Position(current.project(), current.generation(), revision);
            if (cursor(candidate).equals(supplied.getFirst())) {
                String frame = revision == current.revision()
                        ? ": current\n\n"
                        : "event: presence.changed.v2\ndata: {\"revision\":" + current.revision() + "}\n\n";
                return Optional.of((RETRY + frame).getBytes(StandardCharsets.UTF_8));
            }
        }
        return Optional.empty();
    }

    private String session(Session.Key id, Session facts) {
        String opaque = handle("session", id.project(), id.provider(), id.sessionId(), id.incarnation());
        return String.format(Locale.ROOT,
                "{\"sessionId\":\"%s\",\"liveness\":\"%s\",\"activity\":\"%s\","
                        + "\"assignment\":\"%s\",\"interaction\":\"%s\"}",
                opaque, facts.liveness().name().toLowerCase(Locale.ROOT),
                facts.activity().name().toLowerCase(Locale.ROOT),
                facts.assignment().name().toLowerCase(Locale.ROOT),
                facts.interaction().name().toLowerCase(Locale.ROOT));
    }

    public byte[] encode(Snapshot snapshot) {
        var sessions = snapshot.sessions().entrySet().stream()
                .map(entry -> session(entry.getKey(), entry.getValue()))
                .sorted().collect(Collectors.joining(","));
        return String.format(Locale.ROOT,
                "{\"revision\":%d,\"cursor\":\"%s\",\"availableCount\":%d,\"sessions\":[%s]}",
                snapshot.position().revision(), cursor(snapshot.position()), snapshot.availableCount(), sessions)
                .getBytes(StandardCharsets.UTF_8);
    }
}
