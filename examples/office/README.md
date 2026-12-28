# Follow ten sessions in a local office

Run this from the checkout root with Java 25. Gradle needs access to public dependencies on the first run.

```sh
./gradlew clean :pulse-local:officeDemo --max-workers=2
```

The example starts a temporary loopback listener with in-memory storage, runs the client and shuts both down. It uses synthetic observations and checked-in fixtures. No Studio instance, workflow CLI, account or external service is required. Gradle compiles the example with the tests and runs its main class without a JUnit launcher.

```text
Spec Kitty WP01 → desk 1
Spec Kit T001 → desk 2
response   rev  busy  idle  waiting  unknown  ended  available
snapshot    28     6     4        0        0      0          4
gap         32    10     0        0        0      0          0
gap         36     6     4        0        0      0          4
changed     37     6     3        0        1      0          3
changed     39     5     2        1        1      1          2
current     39     5     2        1        1      1          2
```

## Read the trace

The [host](../../pulse-local/src/test/java/dev/ocelle/pulse/example/OfficeDemo.java) verifies an empty initial snapshot, then starts ten sessions. Six are busy. The other four have explicit idle, unassigned and clear evidence. The client always displays Pulse's `availableCount`. An idle signal alone cannot establish availability.

The host resolves WP01 and T001 once at revision 28 with separate project-scoped permits, trusted synthetic session bindings and the [Spec Kitty](../../contracts/fixtures/kitty/current.json) and [Spec Kit](../../contracts/fixtures/speckit/generated.md) fixtures. Desk numbers are local host labels. Work links never travel over the presence stream. The example changes activity evidence without assigning or completing any workflow item.

The [HTTP client](../../pulse-local/src/test/java/dev/ocelle/pulse/example/OfficeClient.java) keeps the last snapshot cursor and sends it as `Last-Event-ID` to `/v2/presence/events`. Each response ends after a single event or comment. The host advances a simulated clock by the three-second retry interval between requests.

- At revisions 32 and 36, four activity changes between reads cause HTTP 409. Each time the client fetches the complete snapshot and replaces its map of opaque session handles.
- The client skips a retry. At twelve seconds desk ten's liveness expires during the interruption. On reconnect the revision notification triggers a snapshot refresh. The session remains visible as unknown and drops out of availability.
- At revision 39 desk nine awaits input and desk six has ended. The next current comment leaves the view untouched.

Run the [integration tests](../../pulse-local/src/test/java/dev/ocelle/pulse/example/OfficeDemoTest.java) to check stable identities, refreshed state against a fresh snapshot and rejection of missing or duplicated roster data.

```sh
./gradlew :pulse-local:test --tests '*OfficeDemoTest' --max-workers=2
```
