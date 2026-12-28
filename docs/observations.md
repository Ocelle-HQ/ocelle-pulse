# Submit a local runtime observation

For the long-running Quarkus service, use the [supervised producer integration](supervised-producers.md) to revoke access on disconnect. The direct bindings below remain available to independent Java hosts.

A trusted Java host explicitly opts in a producer with `LocalObservations.open(commands, clock, scope, expiresAt)`. Pass a host-controlled clock, an absolute permit expiry and a `LocalObservations.Scope` containing the authorised project, provider and source. Keep command and query ports in the host. A producer receives only its own endpoint, permit and expected project position.

The permit is an opaque in-process object. Only the exact instance created for this binding authorises submission, up to but excluding its expiry instant. Opening another binding creates an independent permit. Disconnecting does not revoke a retained permit. Keep lifetimes short and stop issuing bindings when collection ends. Keep permits out of storage, diagnostics, URLs and webviews. This adapter assumes trusted code in the host process. It opens no listener and grants no read access.

## Envelope

Use the [v1 schema](../contracts/events/v1/observation.json) and [synthetic start example](../contracts/events/v1/examples/start.json). Send one UTF-8 object of at most 2,048 bytes including whitespace. Use unique keys and integer tokens without fractions or exponents. Unknown fields, duplicate names, trailing values, malformed UTF-8 and versions other than 1 are rejected. The byte limit, token syntax, clock and binding checks apply in addition to JSON Schema validation.

- Generate opaque 128-bit IDs represented by 32 lowercase hexadecimal characters. Never encode content, paths or credentials in IDs. The producer repeats the bound project, provider and source for scope checks. Only the host binding supplies the accepted scope.
- Project, provider, sessionId and incarnation identify one session. A new start after an end requires a new incarnation. Each source generates a distinct eventId per observation in that session.
- Use one signal per observation. START and HEARTBEAT establish liveness only. END closes the incarnation. IDLE and BUSY describe activity, ASSIGNED and UNASSIGNED describe work, and PENDING and CLEAR describe outstanding interaction.
- Supply observedAt in Unix milliseconds. The host accepts times from 60 seconds ago through now, inclusive. Evidence expires 30 seconds after observation. Delayed evidence cannot extend its own lifetime. Use a store replay window of at least 60 seconds.
- If supplied, sequence is a nonnegative signed 64-bit integer. Use the same ordering mode for that source throughout the session. Without sequence, observation time orders updates. Preserve integer precision in the producer.

## Results and retries

Call `binding.endpoint().submit(binding.permit(), expectedPosition, bytes)`. The host supplies the expected project, generation and revision separately. The return value contains only a result code.

| Result | Producer action |
| --- | --- |
| COMMITTED | The project revision advanced once. |
| CONFLICT | Ask the host for a fresh position. Retry the identical observation only in the same project and store generation. |
| UNCHANGED | A duplicate, stale observation or closed session caused no change. Stop retrying. |
| UNAUTHORIZED | Stop and obtain a new authorised binding through the host. |
| REJECTED | Correct invalid input or scope. Never change the contents of an accepted event ID. |

A retry after a lost response must preserve the identity, signal, time and sequence. A fresh position lets the domain recognise a duplicate within the replay window. After a store reset the host must re-establish scope and collect fresh observations.

The adapter discards input after parsing. It has no raw payload log, replay buffer, database or event publisher. Only validated metadata reaches the command port. The memory store lasts for the instance lifetime. A durable adapter needs its own retention and purge policy. Clients should receive revision changes through the host, never producer input.

## Verification

Run `./gradlew :pulse-local:test --tests '*LocalObservationsTest'`. The fixture uses a clock fixed at 1700000000000 Unix milliseconds. The [invalid example](../contracts/events/v1/examples/rejected-private-field.json) exercises rejection of a synthetic private field. The suite checks diagnostics, results, immutable snapshots, retries and scope isolation. Run `./gradlew clean assure` for the full build and coverage checks.
