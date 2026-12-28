# Resume presence updates

A trusted native client can reconnect after sleep without guessing which sessions changed. Start with the [local snapshot](snapshot.md). Use its cursor to check for changes on the same loopback listener. The [OpenAPI 2.1 contract](../contracts/openapi/v2/presence.yaml) adds a finite server-sent event response.

## Reconnect from the snapshot

1. Apply the whole snapshot and save its revision and opaque cursor together.
2. Send `GET /v2/presence/events` with `Authorization: Bearer <grant>` and `Last-Event-ID: <snapshot cursor>`. The optional `X-Pulse-Project` header must match the grant. Keep credentials and cursors out of URLs and logs.
3. Read one UTF-8 frame and close the response. A comment means the snapshot is still current. A [presence.changed.v2](../contracts/events/v2/presence-changed.json) event carries the newest revision. If it is newer than the applied revision, refetch and apply the complete snapshot. Ignore repeated or older notifications for this generation.
4. Wait at least three seconds between event requests, including after a refresh. On a disconnect before a complete frame, retry with the last **applied** cursor. Back off on repeated errors, for example to 6, 12, 24 and then 30 seconds. Stop when the client no longer needs updates.

Read revisions as signed 64-bit integers. A notification never advances the cursor by itself. Use a host HTTP client that can set the headers and handle recovery explicitly.

## Two updates during a disconnect

Suppose a client holds revision 0. A start and an idle observation commit before its next request. The server coalesces them into one frame containing the [synthetic example](../contracts/events/v2/examples/changed.json).

```text
retry: 3000
event: presence.changed.v2
data: {"revision":2}

```

Refetching may return revision 2 or later. A repeated revision 2 notification can then be ignored. On the next check with a current cursor the server sends a comment.

```text
retry: 3000
: current

```

Each request reads the current projection and reconciles expiry even during silence. A comment never refreshes an agent, an assignment or the read grant.

## Recovery and limits

A cursor is valid for this listener, authenticated project and store generation while its grant is valid and it trails by at most two revisions. The server recomputes up to three candidate handles. It stores no cursor history or per-reader queue. Each success sends a single fixed-length response under 128 bytes and closes the connection immediately after writing it. A slow reader can miss intermediate changes. The next check either returns the latest invalidation or requires recovery.

| Response | Client action |
| --- | --- |
| 409 | Missing, duplicate, foreign or invalid cursor, a gap beyond two revisions, or store replacement. Fetch a fresh snapshot and replace the entire local state even if the revision decreased. |
| 401 | Stop reconnecting. Obtain a fresh host grant and snapshot. |
| 403 | Stop and check the project scope with the host. |
| 404 or 405 | Correct the URL or method. |
| 503 | Back off and retry with the applied cursor. |

Run `./gradlew :pulse-local:test --tests '*LiveUpdatesTest'` for real listener tests. They exercise reconnects, duplicate delivery, grant expiry, missing and foreign cursors, store replacement, a slow reader and silent session expiry.
