# Check supervised project health privately

A trusted Java supervisor can distinguish an empty office from an unavailable
store without polling a public management endpoint. Inject the CDI singleton
`dev.ocelle.pulse.runtime.HostHealth` into the native integration running inside
the [Quarkus host](quarkus.md). This uses SmallRye Health directly and adds no
management listener or HTTP routes. No check runs until the supervisor asks.

## Read the three signals

Pass the current read grant over the private in-process boundary. Keep the
grant and probe out of logs, URLs, external processes and browser contexts.

```java
var probe = health.open(grant);
var report = probe.inspect();
var started = report.startup().getStatus();
var ready = report.readiness().getStatus();
var live = report.liveness().getStatus();
```

The check takes one authenticated snapshot per inspection, including the
inspection at open. Run it on a worker thread. Normal reconciliation applies,
so an expired session can become unknown. Polling does not create sessions,
renew liveness or signal assignment. The response carries only fixed check
names and UP or DOWN. For readiness alone, use the probe's MicroProfile
`HealthCheck.call()` method.

| Condition | Startup | Readiness | Liveness |
| --- | --- | --- | --- |
| Authorized host can read its store, even with no sessions | UP | UP | UP |
| Store operation fails after authorization | UP | DOWN | UP |
| Previously issued probe loses authorization | DOWN | DOWN | DOWN |

Opening a probe before supervised startup or with invalid authority throws
`SecurityException`. The checks describe service availability under the
current grant. They do not establish JVM process liveness. After any rotation,
discard the old probe and open another with the fresh grant. A failed
rotation, expiry or shutdown revokes the old handle. On storage failure,
stop routing work and check the private data directory before retrying.
Never fall back silently to an empty store.

## When a second SQLite writer runs ahead

If another writer saves a future evaluation time for the same project,
an authorized probe reports readiness DOWN even if the file is accessible.
Stopping that writer prevents further advances. The saved time persists,
so restarting Pulse before the clock catches up can fail at startup.

Check the writers' clocks and stop routing reads. Once the host clock
reaches the saved time, retry with a current grant. If the host stopped,
start it again and open a fresh probe. Resume reads only when readiness
returns UP. See [SQLite clock recovery](sqlite.md#clock-recovery).

## Opt in to local measurements

Inject `dev.ocelle.pulse.runtime.HostTelemetry` in the same trusted process.
Supply a dedicated Micrometer registry and OpenTelemetry meter. For example,
the [collector fixture](../pulse-quarkus/src/test/java/dev/ocelle/pulse/runtime/HostTelemetryTest.java)
uses the test-only OpenTelemetry SDK with an empty resource and in-memory reader.

```java
var reader = InMemoryMetricReader.create();
var registry = new SimpleMeterRegistry();
try (var provider = SdkMeterProvider.builder().setResource(Resource.empty())
             .registerMetricReader(reader).build()) {
    telemetry.capture(grant, registry, provider.get("pulse"));
    var signals = reader.collectAllMetrics();
} finally {
    registry.close();
}
```

Each call records the same two counts in Micrometer distribution summaries
and OpenTelemetry histograms. Each observation measures sessions at the time
of sampling. The sum over multiple calls is **not** the current count.

- `pulse.sessions.retained` counts all sessions retained in the snapshot.
- `pulse.sessions.available` counts those meeting the domain availability rules.

Both use fixed names, no labels and no session identifiers. Pulse records
OpenTelemetry observations against a root context to exclude caller traces.
Keep the collectors private. Avoid common tags, resource detection, tracing
bridges and network exporters which could attach host or request metadata.

A capture costs one authorized snapshot read plus two measurements per
collector. Snapshot work scales with retained sessions. Sample on a worker
thread at a bounded interval and reuse the collectors. An unavailable store
or rejected grant stops sampling before publication. Discard partial results
if a collector fails. Stop calling `capture` and close both collectors to
disable and release them. The host schedules no collection and installs no
global SDK, tracing agent or exporter. No environment setting is required for
offline use.

## Verify the defaults on Linux

Run `./gradlew :pulse-quarkus:check` for the local collectors, storage failure,
private API and lifecycle checks. On a host supporting user namespaces, run
the packaged smoke checks again without a network interface beyond loopback.

```sh
unshare --user --map-root-user --net python3 -B tools/quarkus/smoke.py
unshare --user --map-root-user --net python3 -B tools/quarkus/supervision.py
```

Both checks inspect the JVM's open TCP and UDP sockets at readiness and
require a clean shutdown. This observation covers readiness only. Namespace
isolation prevents external traffic throughout the run.
