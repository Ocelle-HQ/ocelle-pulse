// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.runtime;

import dev.ocelle.pulse.http.SnapshotJson;
import io.smallrye.common.annotation.Blocking;
import jakarta.inject.Singleton;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;
import java.security.GeneralSecurityException;
import java.util.List;
import java.util.Optional;

/** Serve finite local reads. Neither a URL nor a request header can select the project. */
@Path(PresenceResource.SNAPSHOT)
@Singleton
@Blocking
public class PresenceResource {
    static final String SNAPSHOT = "/v2/presence";
    static final String EVENTS = SNAPSHOT + "/events";
    private final Bootstrap host;
    private final SnapshotJson json;

    PresenceResource(Bootstrap host) throws GeneralSecurityException {
        this.host = host;
        json = new SnapshotJson();
    }

    @GET
    public Response snapshot(@Context HttpHeaders headers) {
        return respond(headers, false);
    }

    @GET
    @Path("events")
    public Response events(@Context HttpHeaders headers) {
        return respond(headers, true);
    }

    private static String grant(List<String> values) {
        if (values.size() != 1 || !values.getFirst().regionMatches(true, 0, "Bearer ", 0, 7)) {
            throw new SecurityException("Missing grant");
        }
        return values.getFirst().substring(7);
    }

    private Response respond(HttpHeaders headers, boolean events) {
        var request = headers.getRequestHeaders();
        try {
            String token = grant(request.getOrDefault(HttpHeaders.AUTHORIZATION, List.of()));
            var snapshot = host.read(token);
            var expected = List.of(snapshot.position().project());
            if (!expected.equals(request.getOrDefault("X-Pulse-Project", expected))) {
                return empty(403).build();
            }
            Optional<byte[]> body = events
                    ? json.event(snapshot.position(), request.getOrDefault("Last-Event-ID", List.of()))
                    : Optional.of(json.encode(snapshot));
            host.check(token);
            if (body.isEmpty()) {
                return empty(409).build();
            }
            var response = empty(200).entity(body.get()).header(HttpHeaders.CONTENT_LENGTH, body.get().length);
            if (events) {
                return response.type("text/event-stream").header("Connection", "close").build();
            }
            return response.type("application/json").build();
        } catch (SecurityException denied) {
            return empty(401).header(HttpHeaders.WWW_AUTHENTICATE, "Bearer").build();
        } catch (RuntimeException unavailable) {
            return empty(503).build();
        }
    }

    private static Response.ResponseBuilder empty(int status) {
        return Response.status(status).header(HttpHeaders.CACHE_CONTROL, "no-store");
    }
}
