# Check the Quarkus host

A trusted Linux supervisor can keep one project open across credential renewals.
Opt in to the v2 HTTP listener for authenticated snapshots and finite events.
The [original local launcher](local-service.md) remains available separately.
With no host settings the packaged process runs the original empty CDI probe.
For [health checks and session counts](health.md), use a trusted in-process
integration with the current read grant. Both work with the listener disabled.

## Run one supervised project

Use a private local filesystem, an account dedicated to the trusted host and
JDK 25. Build once from the repository root. Start the process in the foreground.

```sh
./gradlew :pulse-quarkus:quarkusBuild
parent=$(mktemp -d)
PULSE_PROJECT=demo PULSE_STORE=memory PULSE_RUN_DIR="$parent/run" \
  java --enable-native-access=ALL-UNNAMED -jar pulse-quarkus/build/quarkus-app/quarkus-run.jar
```

Set all three variables together. Use an opaque project identifier of 1–128
ASCII letters, digits, underscores or hyphens. The run directory must be new,
under an existing private directory (0700) that you control. Use absolute
canonical paths. Do not share the parent with untrusted writers. For persistence
select `PULSE_STORE=sqlite` and also set `PULSE_DATA_DIR` to an existing
private directory outside the runtime directory. Reuse that data directory and
project on restart. Follow the [SQLite backup procedure](sqlite.md) before
switching versions. Memory mode starts fresh and takes no data directory.

The trusted reader opens `read.token` in the run directory (0600). Keep this
value in native process memory. Never print it, forward it to a webview or put
it in arguments or URLs. A new read grant atomically replaces the previous
one every minute and immediately revokes it. Each grant expires after at most
120 seconds. Reopen the file after a rotation. If no valid grant is available,
treat presence as unknown. Reads use the host's project and clock.

Send SIGTERM to stop the service and wait for exit before starting another
instance. Normal shutdown revokes access and removes the private handoff.
After an abrupt exit, confirm the old process has stopped and use a fresh
runtime directory. Never reuse a stale token. Remove only your own abandoned
handoff files. To return to the original probe, omit all host variables.

## Verify a Windows desktop launch

Native Windows x64 support is awaiting [packaged verification](https://github.com/Ocelle-HQ/ocelle-pulse/issues/70).
Use a standard user, Java 25 with `--enable-native-access=ALL-UNNAMED`
and a local fixed NTFS drive. Start with `PULSE_STORE=memory`, no producer
settings and a new `PULSE_RUN_DIR` under a trusted, private parent. The
owner must be the current user with full control inherited by both files
and directories. Only SYSTEM and built-in Administrators may also have
access. Keep ancestors under trusted control. Avoid aliases and junctions.

Wait for production startup and the private `keep.running` and `read.token`
files. If using HTTP, follow the listener checks below. Open the grant with
read, write and delete sharing. A reader can finish reading the old file
across rotation. Reopen the path to obtain the new grant. The old grant
must fail authentication even if the old file handle remains readable.

If ordinary atomic replacement fails on Windows, Pulse rechecks both file
identities and requests an NTFS extended rename with replacement and POSIX
semantics. The destination remains present throughout. A sharing conflict
can be retried up to 40 times at 50 ms intervals. If rotation still fails,
the host reports `Cannot refresh Pulse grant [rotation-failed]`, revokes
access and requests a nonzero exit. Check reader sharing and local filesystem
support before restarting with a fresh directory. Never update a live grant
in place.

For a graceful stop, close all readers and delete only `keep.running` in
this launch's directory. The host checks once per second, revokes grants,
closes the store and requests Quarkus shutdown. Wait up to ten seconds for
exit code zero, a `Pulse stopped` message and removal of the runtime directory.
This mechanism uses neither a console nor stdin. It is absent from the probe.

Forced process termination can bypass cleanup. Confirm exit, use a fresh
runtime directory and remove only verified remnants of your own launch.
Do not reuse an old grant or delete entries whose ownership is uncertain.

## Enable the supervised HTTP listener

Add `PULSE_API=true` to the launch environment above. The supervisor must
start the packaged production application with a clean environment and
capture its standard output. Wait for the production startup message and
take the port from `Listening on: http://127.0.0.1:<port>` for this process.
Use only that numeric port on IPv4 loopback. Never follow redirects, forward
requests to a proxy or trust a URI from a previous launch. The listener binds
an ephemeral port and refuses to start without supervision. Omitting
`PULSE_API` keeps the original transport-free behavior.

Read the grant from the private file described above. Send it as a bearer
credential on `GET /v2/presence` and use the returned cursor to
[resume finite events](live-updates.md) on `GET /v2/presence/events`.
The optional `X-Pulse-Project` header asserts the expected project.
On a 401, reopen the grant file and retry with fresh authority. A 409 requires
a new snapshot. The listener uses HTTP/1.1 so a single SSE frame can close
the connection explicitly. Queries, v1, development pages and schema routes
are unavailable. No public OpenAPI endpoint or Swagger UI is needed.

For rollback, stop the process, omit `PULSE_API` and use a fresh runtime
directory. The preview launcher can serve a separate in-memory project.
It cannot recover a supervised SQLite project.

## Run the packaged check

The build copies the [v2 document](../contracts/openapi/v2/presence.yaml)
into the application resources. SmallRye generates
`pulse-quarkus/build/openapi/openapi.yaml` at build time. The schema check
compares that result to the complete source and exercises changed documents
as negative controls. Route behavior is verified separately through the
[shared HTTP suite](http-conformance.md).

From the repository root with JDK 25 on PATH and Python 3 with PyYAML installed, run

```sh
./gradlew :pulse-quarkus:check
```

The supervised smoke checks refusal of a pre-existing runtime directory and an invalid mode, then starts and stops both storage modes twice. It compares grants across restarts without logging them. A controlled clock test covers rotation past 900 seconds and expiry.

On Linux the original probe check builds the JVM application and starts it in an empty temporary
directory. The startup hook queries an in-memory project through the existing
`PresenceQueries` port. The smoke test waits up to 15 seconds for an empty
snapshot and the production profile, checks the process's TCP and UDP sockets
through Linux procfs, sends SIGTERM and requires shutdown confirmation within
10 seconds. An orderly JVM shutdown can report exit 143 on Linux. Socket
inspection describes the instant of readiness only. It cannot prove the absence
of transient outbound traffic. On other platforms the Linux smoke task is absent.

For a manual run, keep the entire generated directory together and use

```sh
./gradlew :pulse-quarkus:quarkusBuild
java -jar pulse-quarkus/build/quarkus-app/quarkus-run.jar
```

Expect `Pulse ready: 0` and the production profile. Press Ctrl+C to stop.
With no host settings the bootstrap opens no listener.
Use the packaged JVM command above, since development mode can enable extra services.

## Dependency and licence review

The module uses the Quarkus Gradle plugin, platform BOM, Arc, REST and SmallRye OpenAPI extensions
at 3.33.5.1. The BOM is a regular platform so the existing local adapter
retains Jackson Core 2.23.1. The build obtains public inputs from the Gradle
Plugin Portal and Maven Central. Gradle resolves the plugin when configuring
the build. Only the new module depends on Quarkus.

Review `pulse-quarkus/buildscript-gradle.lockfile` for the plugin classpath,
`pulse-quarkus/gradle.lockfile` for the application and test inputs, and
`gradle/verification-metadata.xml` for the accepted SHA-256 digests. Check a
fresh Gradle cache before promoting an upgrade. To exercise rejection in a
disposable checkout, remove just the artifact entry for
`quarkus-arc-3.33.5.1.jar` from the verification metadata and run
`./gradlew clean :pulse-quarkus:check`. Require a dependency verification
failure naming that JAR, then restore the file and confirm the same build passes.

Pulse is EUPL-1.2. [Quarkus](https://github.com/quarkusio/quarkus/blob/3.33.5.1/LICENSE)
uses Apache-2.0. Transitive libraries carry their own terms, including BSD-2-Clause
for CRaC and the EPL-2.0 or GPL-2.0 with Classpath exception choice for Parsson.
Use the generated `pulse-quarkus/build/quarkus-app/quarkus-app-dependencies.txt`
and the actual packaged JARs to inventory versions and review POMs, licences
and notices before distribution. This check grants no distribution approval.
The existing local JVM bundle and its licence inventory remain separate.

## Diagnose supervised startup

After a nonzero exit before readiness, look for the following fixed messages
in the child process output. Quarkus can prefix a line with an exception
class. Match the complete message including any bracketed suffix.

| Message | Supervisor response |
| --- | --- |
| `Cannot start Pulse host [invalid-configuration]` | Correct missing or malformed project, storage, path or producer settings before retrying. Use absolute paths and supply the data directory only for SQLite. |
| `Cannot start Pulse host [unsupported-capability]` | A required operation is unavailable. Check runtime, filesystem and input support on this host. Keep privacy checks enabled. |
| `Cannot start Pulse host` | Treat the cause as unknown. Check the private parent, fresh runtime directory and store health locally. Preserve existing files. |

Treat an absent or unrecognized message as unknown. An ordinary I/O error
does not establish that the platform is unsupported. Never switch stores
automatically. Wait for exit and retry with a fresh runtime directory.
Record the category alone in supervisor diagnostics. Keep process logs,
launch settings, paths and grants private. These messages apply to host
initialization. The empty probe, listener configuration and later grant
renewals have separate lifecycle checks.
