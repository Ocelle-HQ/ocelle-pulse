# Check a Pulse HTTP host

Run the [v2 snapshot](../contracts/openapi/v2/presence.yaml) and [finite event](live-updates.md) scenarios against the existing JDK listener with Java 25.

```sh
./gradlew :pulse-local:test --tests '*JdkHttpContractTest'
```

The tests use a fresh project per listener. They start at revision zero, receive a change for revision one, read a replacement snapshot, then miss three updates. The old cursor must return 409. A new snapshot at revision four must show one available session and its cursor must yield a current comment. Requests are individual protocol probes with a five-second timeout. Production clients must still wait at least three seconds between event requests.

The same suite checks missing, invalid and expired grants on both endpoints, the unserved v1 snapshot and cache prevention. A separate negative control injects an extra field into an otherwise valid snapshot. Failure messages must omit the payload. This checks representative wire states and leaves the full schema and JDK-specific regression tests in place.

## Add a second runtime

1. In its Gradle module, add `testImplementation(testFixtures(project(':pulse-local')))` to the test dependencies. Keep fixture classes out of the shipped application.
2. Extend [PresenceHttpContract](../pulse-local/src/testFixtures/java/dev/ocelle/pulse/testing/PresenceHttpContract.java). Implement `open` as shown by [JdkHttpContractTest](../pulse-local/src/test/java/dev/ocelle/pulse/http/JdkHttpContractTest.java). Use the supplied query port, project, expiry and clock throughout the listener lifetime. The tests advance that clock without sleeping.
3. Bind a fresh HTTP listener to 127.0.0.1 on an ephemeral port. Return its port and private grant through the fixture only once it can accept requests. Close the listener and release its resources in `Host.close()`. Do not log request headers, payloads or credentials.
4. Run both test classes and confirm both inherited scenarios execute on each host. A passing JDK run alone establishes no evidence about the other runtime.


## Exercise the packaged Quarkus service

Run `./gradlew :pulse-local:test :pulse-quarkus:check` with Java 25 and
Python 3 with PyYAML on Linux. The inherited tests in
[QuarkusHttpContractTest](../pulse-quarkus/src/test/java/dev/ocelle/pulse/runtime/QuarkusHttpContractTest.java)
launch a child JVM and write synthetic observations through a separate
SQLite adapter against its private database. The shared assertions exercise
the same snapshots, assignment uncertainty and finite events on each transport.

The JDK fixture expires access by advancing its clock. The packaged fixture
restarts on a fresh port and rejects the previous grant. PresenceResourceTest
also advances the supervised clock to the exact expiry instant for both routes.
The Linux smoke checks the actual socket address, startup refusal, unsupported
methods, denied routes, duplicate headers, cache policy and shutdown cleanup.
These checks require no real agent sessions or test-only HTTP routes.
