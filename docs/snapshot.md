# Read a local presence snapshot

A native client can read the project's current session state and available count in one request. The [v2 contract](../contracts/openapi/v2/presence.yaml) represents unknown assignment separately from confirmed unassigned. The [v1 draft](../contracts/openapi/v1/presence.yaml) remains available for comparison. Its required boolean could not express uncertainty, so the server only serves v2.

## Start and close the listener

The trusted host chooses a project after checking its own permissions. Give each authorised reader a separate listener and a short expiry. Use the same nondecreasing clock as the command handlers.

```java
try (var server = new SnapshotServer(queries, project, expiresAt, clock)) {
    var request = HttpRequest.newBuilder(server.uri())
            .header("Authorization", "Bearer " + server.token())
            .header("X-Pulse-Project", project)
            .GET().build();
    var response = client.send(request, HttpResponse.BodyHandlers.ofString());
    // Consume a snapshot only when response.statusCode() is 200.
}
```

Use Java 25 with `dev.ocelle.pulse.http.SnapshotServer`, `PresenceQueries`, an `Instant` expiry and an `InstantSource` clock. The JDK HTTP server listens on an ephemeral port at 127.0.0.1. The host can revoke access by closing it. The generated bearer credential authorises reads of one project. Keep the token and request headers in the native host, outside URLs, logs and webviews. Local HTTP offers no transport encryption. Use a trusted local machine.

## Read the result

Send `GET /v2/presence` without query parameters. The optional project header asserts the expected scope. Omitting it uses the host's scope. A new empty project returns revision zero and an empty array. A read reconciles overdue deadlines. At the deadline the expired fact becomes unknown. Only live, idle, explicitly unassigned sessions with clear interaction count as available.

The session handle identifies one scoped incarnation for the listener's lifetime. The cursor identifies the authorised project, store generation and revision. Treat both as opaque. Neither authorises a request. Fetch a fresh snapshot after a gap, listener replacement or store reset. A stream is outside this endpoint's scope.

Responses use `Cache-Control: no-store`. Errors have empty bodies. Renew the grant through the host on 401. Check project scope on 403, path and query on 404 and method on 405. A 503 indicates the query could not supply a snapshot.

## Verify the contract

Run the following commands at the repository root. The optional Python contract check uses PyYAML 6.0.3 and jsonschema 4.26.0. The regular Java build needs neither package.

```sh
./gradlew clean assure --max-workers=2
python3 contracts/openapi/validate_snapshot.py
ci/check-tools.sh
```

The HTTP test captures three synthetic responses under the local build directory. The Python check validates these responses and the published examples against the OpenAPI 3.1 response schema. It also checks that a string revision and an unrecognised field fail. The final command validates both OpenAPI documents on Linux x86-64.
