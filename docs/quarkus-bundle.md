# Rehearse the local Quarkus JVM service

Use the candidate to check Studio's side of the process boundary on Linux x64.
The client is a test harness with synthetic records. No Studio installation,
real account or external collector is needed. Keep this rehearsal separate
from [the preview distribution](distribution.md). For a signed download follow
the [release guide](release.md). Relative links in this guide refer to the
trusted source checkout at the revision recorded in SOURCE.

## Build from a trusted checkout

Use a clean checkout, JDK 25, Python 3.10+ with PyYAML, Bash, GNU
coreutils, iproute2 and Linux user and network namespaces. The release
rollback drill also requires Python SQLite 3.37+ for STRICT tables. Use a private working directory. Prime
the Gradle wrapper, dependencies and verification inputs while online.

```sh
./gradlew clean assure :pulse-local:stageRuntime
timeout 30m tools/quarkus/rehearse.sh
```

The second command requires no downloads. It makes two clean builds with
dependency verification, compares archive hashes and provenance, and tries
both altered bytes and a wrong commit. It extracts the verified candidate
to a temporary directory, brings up only loopback in a new network namespace
and runs the client. A failed isolation step stops the rehearsal. Use
`tools/quarkus/rehearse.sh 70` for one renewal during development. The
default 915-second run checks the service beyond the preview limit.

The output directory is `build/quarkus-distribution`. Retain the ZIP,
`SHA256SUMS`, `provenance.json`, the full commit ID and the build log.
A local checksum detects a rebuild difference. A recipient needs the
expected digest and revision from a trusted source independent of the ZIP.
Local provenance carries no release signature.

The archive preserves dependency JARs. Quarkus assigns proxy keys in
concurrent build order. The bundler renumbers those generated keys
consistently across recorded startup classes before packaging. Recheck
these assumptions on any Quarkus change. Review the inventory, embedded
notices and applicable licences before distributing anything.

## Verify and run offline

From a trusted checkout, set ARCHIVE, SHA256 and COMMIT to the candidate
path and expected values. Choose an unused extraction directory.

```sh
python3 -B tools/quarkus/bundle.py verify "$ARCHIVE" "$SHA256" "$COMMIT" --extract candidate
python3 -B tools/quarkus/office.py java --enable-native-access=ALL-UNNAMED -jar "$PWD/candidate/quarkus-run.jar"
```

The second command creates private temporary state and launches the service
twice. It checks loopback binding, access errors, a finite event stream and
ten projected sessions moving from six busy to ten and back to six. It then
stops the writer, restarts on the same SQLite directory, checks recovered
state and rejects the previous grant and cursor. The reader samples fresh
grants through rotation and checks that old grants fail. Activity can expire
during that period. Each launch reports time to the first authenticated read
and Linux VmHWM in KiB before shutdown. Check host load before comparing runs.

## Optional private producer

For a normal integration, use the [supervised launch settings](quarkus.md).
A trusted supervisor can additionally set `PULSE_STDIN_SOURCE` and supply
an inherited anonymous pipe as stdin. Leave the setting absent to disable
collection. Use independent 32-character lowercase hexadecimal project and
source handles. The host fixes the provider to Codex and creates one scoped
launch. Only the trusted supervisor may hold the write end. Close unused
descriptors and never pass the pipe to untrusted processes.

Linux checks stdin through procfs. The Windows adapter uses Java 25 native
access to inspect the existing standard input handle. Supply the read end of
a Win32 `CreatePipe` pipe. Pulse checks for a readable, single-instance
byte pipe on the server end without consuming the first frame. A file,
console or unavailable handle fails startup. A named pipe can share these
properties. They do not authenticate the writer. The supervisor must control handle inheritance.
Full Windows host support still requires the packaged rehearsal in #70.

Send only [projected Codex records](observations.md). Each ASCII line
contains SessionStart, UserPromptSubmit or Stop, a tab, a 32-character
lowercase hexadecimal session handle and LF. Never send raw hook JSON.
The host supplies ordering, observation time and event identity. The pipe
has no acknowledgements or replay protocol. Read the authenticated snapshot
to confirm state. Malformed input, a failed admission or EOF ends ingestion.
Use bounded writes away from control threads. A writer can block if it keeps
writing after the host stops consuming. Close it promptly after the burst.
No new frames are admitted after the initial
120-second deadline, even when the read grant rotates. A fresh process
creates a fresh incarnation. An idle hook alone cannot prove availability.

## Stop and fall back

Send SIGTERM and wait for the private handoff directory to disappear.
Discard the old grant and cursor. Keep the data directory private. For
rollback, retain an independently verified known-good archive and its
matching backup. Test on a disposable copy before replacing anything.
The rehearsal also verifies and runs the separate preview in temporary
A/B/A installations with fresh state. This checks fallback to the preview
launcher only. It establishes no database compatibility between versions.
