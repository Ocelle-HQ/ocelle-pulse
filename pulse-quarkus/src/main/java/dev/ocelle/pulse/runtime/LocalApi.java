// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.runtime;

import io.quarkus.vertx.http.HttpServerOptionsCustomizer;
import io.vertx.core.http.HttpServerOptions;
import io.vertx.core.http.HttpMethod;
import io.vertx.ext.web.Router;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Singleton;
import java.util.Map;
import java.util.Set;

@Singleton
class LocalApi implements HttpServerOptionsCustomizer {
    private static final Set<String> ROUTES = Set.of(PresenceResource.SNAPSHOT, PresenceResource.EVENTS);

    private final boolean enabled;

    LocalApi() {
        this(System.getenv());
    }

    LocalApi(Map<String, String> env) {
        enabled = "true".equals(env.get("PULSE_API")) && Supervised.configured(env);
    }

    @Override
    public void customizeHttpServer(HttpServerOptions options) {
        if (!enabled) {
            throw new IllegalStateException("REST requires explicit supervised startup");
        }
        options.setHost("127.0.0.1");
    }

    @Override
    public void customizeHttpsServer(HttpServerOptions options) {
        if (options.getKeyCertOptions() != null) {
            throw new IllegalStateException("Additional TLS listener unavailable");
        }
    }

    @Override
    public void customizeDomainSocketServer(HttpServerOptions options) {
        throw new IllegalStateException("Additional socket listener unavailable");
    }

    void register(@Observes Router router) {
        router.route().order(Integer.MIN_VALUE).handler(context -> {
            var request = context.request();
            var response = context.response();
            if (!ROUTES.contains(request.uri())) {
                response.setStatusCode(404).putHeader("Cache-Control", "no-store").end();
            } else if (!HttpMethod.GET.equals(request.method())) {
                response.setStatusCode(405).putHeader("Allow", "GET").putHeader("Cache-Control", "no-store").end();
            } else {
                context.next();
            }
        });
    }
}
