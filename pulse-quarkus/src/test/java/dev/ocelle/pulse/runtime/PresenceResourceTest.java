// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.runtime;

import static org.junit.jupiter.api.Assertions.*;

import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServerOptions;
import io.vertx.ext.web.Router;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;
import java.net.URI;
import java.net.ProxySelector;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;
import org.jboss.resteasy.reactive.server.jaxrs.HttpHeadersImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PresenceResourceTest {
    private static final Pattern CURSOR = Pattern.compile("\"cursor\":\"([a-zA-Z0-9_-]{43})\"");
    private static final String PROJECT = "demo";
    private static final String AUTH = HttpHeaders.AUTHORIZATION;
    @TempDir Path home;

    private static HttpHeaders headers(String grant) {
        return new HttpHeadersImpl(List.of(Map.entry(AUTH, "Bearer " + grant)));
    }

    private static int status(Response response) {
        try (response) {
            assertFalse(response.hasEntity());
            assertEquals("no-store", response.getHeaderString("Cache-Control"));
            return response.getStatus();
        }
    }

    @Test
    void localHostCannotBindTheRequestedWildcardAddress() {
        var options = new HttpServerOptions();
        var api = new LocalApi(Map.of("PULSE_API", "true", "PULSE_PROJECT", PROJECT));
        api.customizeHttpServer(options);
        assertEquals("127.0.0.1", options.getHost());
        api.customizeHttpsServer(options);
        options.setKeyCertOptions(new io.vertx.core.net.PemKeyCertOptions());
        assertThrows(IllegalStateException.class, () -> api.customizeHttpsServer(options));
        assertThrows(IllegalStateException.class, () -> api.customizeDomainSocketServer(options));
        assertThrows(IllegalStateException.class, () -> new LocalApi().customizeHttpServer(options));
        var orphan = new LocalApi(Map.of("PULSE_API", "true"));
        assertThrows(IllegalStateException.class, () -> orphan.customizeHttpServer(options));
    }

    @Test
    void routerRejectsNonApiTrafficBeforeDispatch() throws Exception {
        var vertx = Vertx.vertx();
        try (var client = HttpClient.newBuilder().proxy(ProxySelector.of(null)).build()) {
            var router = Router.router(vertx);
            new LocalApi().register(router);
            router.route().handler(c -> c.response().setStatusCode(204).end());
            var server = vertx.createHttpServer().requestHandler(router).listen(0, "127.0.0.1")
                    .toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
            var base = URI.create("http://127.0.0.1:" + server.actualPort());
            var api = HttpRequest.newBuilder(base.resolve("/v2/presence")).timeout(Duration.ofSeconds(5));
            var other = HttpRequest.newBuilder(base.resolve("/q/openapi")).timeout(Duration.ofSeconds(5));
            var discard = HttpResponse.BodyHandlers.discarding();
            assertEquals(204, client.send(api.GET().build(), discard).statusCode());
            assertEquals(405, client.send(api.DELETE().build(), discard).statusCode());
            assertEquals(404, client.send(other.GET().build(), discard).statusCode());
        } finally {
            vertx.close().toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
        }
    }

    @Test
    void rejectsExpiredAuthorityAtTheResponseBoundary() throws Exception {
        var now = new AtomicReference<>(Instant.EPOCH);
        var host = new Bootstrap(Bootstrap.queries());
        var run = home.resolve("runtime");
        var resource = new PresenceResource(host);
        host.start(Map.of("PULSE_PROJECT", PROJECT, "PULSE_STORE", "memory", "PULSE_RUN_DIR", run.toString()), now::get);
        try {
            var grant = Files.readString(run.resolve("read.token"));
            var token = headers(grant);
            var missing = new HttpHeadersImpl(List.of());
            assertEquals(401, status(resource.snapshot(missing)));
            assertEquals(401, status(resource.snapshot(new HttpHeadersImpl(List.of(Map.entry(AUTH, "Basic other"))))));
            assertEquals(403, status(resource.snapshot(new HttpHeadersImpl(List.of(
                    Map.entry(AUTH, "Bearer " + grant), Map.entry("X-Pulse-Project", "other"))))));
            assertEquals(409, status(resource.events(token)));
            String cursor;
            try (var snapshot = resource.snapshot(token)) {
                var matcher = CURSOR.matcher(new String((byte[]) snapshot.getEntity(), StandardCharsets.UTF_8));
                assertTrue(matcher.find());
                cursor = matcher.group(1);
            }
            var events = new HttpHeadersImpl(List.of(Map.entry(AUTH, "Bearer " + grant), Map.entry("Last-Event-ID", cursor)));
            try (var current = resource.events(events)) {
                assertEquals(200, current.getStatus());
                assertEquals("close", current.getHeaderString("Connection"));
            }
            now.set(Instant.EPOCH.plusSeconds(120));
            assertEquals(401, status(resource.snapshot(token)));
            assertEquals(401, status(resource.events(events)));
        } finally {
            host.stop();
        }
    }
}
