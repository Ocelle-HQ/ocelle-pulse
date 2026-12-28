// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.http;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import dev.ocelle.pulse.application.PresenceQueries;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.InstantSource;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** One local listener issues one read grant for a project selected by the trusted host. */
public final class SnapshotServer implements AutoCloseable {
    private static final String PATH = "/v2/presence";
    private static final String EVENTS = PATH + "/events";
    private static final String LOOPBACK = "127.0.0.1";
    private final PresenceQueries queries;
    private final String project;
    private final Instant expiresAt;
    private final InstantSource clock;
    private final String token;
    private final SnapshotJson json;
    private final HttpServer server;

    public SnapshotServer(PresenceQueries queries, String project, Instant expiresAt, InstantSource clock)
            throws IOException, GeneralSecurityException {
        this.queries = Objects.requireNonNull(queries);
        this.project = Objects.requireNonNull(project);
        this.expiresAt = Objects.requireNonNull(expiresAt);
        this.clock = Objects.requireNonNull(clock);
        json = new SnapshotJson();
        var secret = new byte[32];
        new SecureRandom().nextBytes(secret);
        token = Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
        server = HttpServer.create(new InetSocketAddress(LOOPBACK, 0), 0);
        server.createContext("/", this::handle);
        server.start();
    }

    public URI uri() {
        var bound = server.getAddress();
        return URI.create("http://" + bound.getAddress().getHostAddress() + ":" + bound.getPort() + PATH);
    }

    /** Deliver only to the trusted native client over a private host channel. */
    public String token() {
        return token;
    }

    private boolean authorized(List<String> values, Instant now) {
        if (values.size() != 1 || !now.isBefore(expiresAt)) {
            return false;
        }
        var header = values.getFirst();
        return header.regionMatches(true, 0, "Bearer ", 0, 7)
                && MessageDigest.isEqual(token.getBytes(StandardCharsets.UTF_8),
                        header.substring(7).getBytes(StandardCharsets.UTF_8));
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            respond(exchange);
        }
    }

    private void respond(HttpExchange exchange) throws IOException {
        var response = exchange.getResponseHeaders();
        response.set("Cache-Control", "no-store");
        var uri = exchange.getRequestURI();
        boolean events = EVENTS.equals(uri.getRawPath());
        if ((!events && !PATH.equals(uri.getRawPath())) || uri.getRawQuery() != null) {
            exchange.sendResponseHeaders(404, -1);
            return;
        }
        if (!"GET".equals(exchange.getRequestMethod())) {
            response.set("Allow", "GET");
            exchange.sendResponseHeaders(405, -1);
            return;
        }
        var headers = exchange.getRequestHeaders();
        var now = clock.instant();
        if (!authorized(headers.getOrDefault("Authorization", List.of()), now)) {
            response.set("WWW-Authenticate", "Bearer");
            exchange.sendResponseHeaders(401, -1);
            return;
        }
        var expected = List.of(project);
        if (!expected.equals(headers.getOrDefault("X-Pulse-Project", expected))) {
            exchange.sendResponseHeaders(403, -1);
            return;
        }
        publish(exchange, now, events);
    }

    private void publish(HttpExchange exchange, Instant now, boolean events) throws IOException {
        var response = exchange.getResponseHeaders();
        Optional<byte[]> payload;
        try {
            var snapshot = queries.snapshot(project, now);
            if (!project.equals(snapshot.position().project())) {
                exchange.sendResponseHeaders(403, -1);
                return;
            }
            payload = events
                    ? json.event(snapshot.position(), exchange.getRequestHeaders().getOrDefault("Last-Event-ID", List.of()))
                    : Optional.of(json.encode(snapshot));
        } catch (RuntimeException unavailable) {
            exchange.sendResponseHeaders(503, -1);
            return;
        }
        if (!clock.instant().isBefore(expiresAt)) {
            response.set("WWW-Authenticate", "Bearer");
            exchange.sendResponseHeaders(401, -1);
            return;
        }
        if (payload.isEmpty()) {
            exchange.sendResponseHeaders(409, -1);
            return;
        }
        if (events) {
            response.set("Connection", "close");
        }
        response.set("Content-Type", events ? "text/event-stream" : "application/json");
        byte[] body = payload.get();
        exchange.sendResponseHeaders(200, body.length);
        exchange.getResponseBody().write(body);
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
