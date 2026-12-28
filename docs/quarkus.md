# Check the Quarkus host on Linux

This optional host exercises Pulse through CDI before a transport is attached.
It opens no API and accepts no observations. Use the [local launcher](local-service.md)
for authenticated snapshots. Stopping this host discards its empty synthetic project.
No data migration or credential handoff is involved.

## Run the packaged check

From the repository root with JDK 25 on PATH and Python 3 installed, run

```sh
./gradlew :pulse-quarkus:check
```

On Linux the check builds the JVM application and starts it in an empty temporary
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
The bootstrap has no HTTP extension, console UI or separate management endpoint.
Use the packaged JVM command above, since development mode can enable extra services.

## Dependency and licence review

The module uses the Quarkus Gradle plugin, platform BOM and Arc extension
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
