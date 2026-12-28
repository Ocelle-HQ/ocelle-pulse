# Run Pulse in a private container namespace

A standalone operator can run the [verified JVM candidate](quarkus-bundle.md)
and an authenticated client on one Linux host without exposing a port to
the host or LAN. The server binds to loopback inside its own network
namespace. Use a trusted client that joins that namespace. Keep the
[existing preview](distribution.md) available separately.

## Rehearse locally

Use Linux x64, a local rootless Docker Engine with BuildKit supporting symbolic
COPY permissions, a local Unix socket, the default engine builder, Python 3 and a private working directory. Start with a
trusted checkout and a [candidate ZIP and adjacent provenance](quarkus-bundle.md).
Set ARCHIVE to its path. Obtain SHA256 and the full source COMMIT independently.
Before the run, [record the rehearsal inputs](../tools/evidence/README.md)
with `target=oci`. Check them again after cleanup and retain the run summary.
The service and test client use public bases. Cache them by digest without
logging in or configuring registry credentials.

```sh
docker pull eclipse-temurin:25-jre-noble@sha256:e1f573688f5faf6da5726c0edc3a52bfd8b160f512532ba3aa5a37a79d5c9ffb
docker pull python:3.13-slim-bookworm@sha256:e7eb637a371cde6969075753238611dfda78dc9eeea4b5790708ebf4f1addee7
umask 077
mkdir -p build/oci
python3 -B tools/oci/rehearse.py "$ARCHIVE" "$SHA256" "$COMMIT" >build/oci/smoke.log 2>&1
```

Run `python3 -B -m unittest discover -s tools/oci` for the offline controls.
Check the exit status and keep the log. The six-minute time limit excludes
bounded cleanup after an interruption. This opt-in rehearsal
verifies the JVM archive before creating a minimal build context. It uses no
registry push, host networking, port mappings or native build. No CI job
runs it. It creates local test images and disposable named volumes, then
removes them. Cached base images and builder layers remain local.

The colocated client runs the shared HTTP checks. It starts with an empty
SQLite store, sends synthetic Codex frames through a supervisor-owned pipe
and observes ten sessions with six, ten and then six busy. A request from
outside the namespace must fail. After SIGTERM the handoff must disappear.
On restart the client rediscovers the port, rejects the previous grant and
cursor, and checks all ten sessions before activity expires. A slow engine
can miss the 30-second activity window. The client also checks the response
to storage loss and recovery. A separate launch with mode 0755 storage
must fail before readiness. Only the disposable SQLite directory has its
permissions changed during this test.

## Run an operator-managed image

Build from a fresh verified context if you need to keep an image. Use a
fresh local tag and retain the complete local image ID printed by Docker.

```sh
set -eu
context=$(mktemp -d)
python3 -B tools/quarkus/bundle.py verify "$ARCHIVE" "$SHA256" "$COMMIT" --extract "$context/candidate" &&
  docker build --builder=default --network=none --pull=false -f tools/oci/Dockerfile \
    --label "org.opencontainers.image.revision=$COMMIT" -t pulse-local:"$COMMIT" "$context"
image=$(docker image inspect --format '{{.Id}}' pulse-local:"$COMMIT")
echo "$image"
```

For a new SQLite installation, record the volume names and image ID
privately. Choose an opaque project identifier. Use a new handoff volume
per launch and reuse only the intended data volume on restart.

```sh
handoff=$(docker volume create)
data=$(docker volume create)
docker run --name pulse-local --pull=never --network=none --read-only \
  --cap-drop=ALL --security-opt=no-new-privileges \
  --tmpfs=/tmp:rw,exec,nosuid,nodev,size=32m,mode=1777 \
  -v "$handoff:/handoff" -v "$data:/state" \
  -e PULSE_PROJECT="$PROJECT" -e PULSE_API=true -e PULSE_RUN_DIR=/handoff/run \
  -e PULSE_STORE=sqlite -e PULSE_DATA_DIR=/state "$image"
```

The JVM runs as UID and GID 10001. The image seeds new volumes with mode
0700 and that owner. SQLite needs an executable temporary filesystem for
its native library. For memory-only operation omit the state mount and
PULSE_DATA_DIR, and set PULSE_STORE to memory. Omit PULSE_STDIN_SOURCE
unless a trusted supervisor implements the [private pipe](quarkus-bundle.md).

Give the trusted client `--network=container:pulse-local`,
`--user=10001:10001` and `-v "$handoff:/handoff:ro"`. Keep it off the data
volume. Pass the ephemeral loopback port from the current startup log.
Follow the [read-grant protocol](quarkus.md) using
`/handoff/run/read.token` and reload after rotation. Never put tokens on
a command line or in an image, environment variable or log.

Use an authenticated snapshot for client readiness. An empty 200 response
with zero sessions is healthy. A 503 indicates unavailable storage.
Keep routing stopped until the read succeeds again. The [in-process health
checks](health.md) remain private. There is no Docker health endpoint or
unauthenticated management listener.

## Stop, inspect and roll back

Stop the client, send `docker stop --signal=SIGTERM --timeout=12 pulse-local`
and verify the shutdown callback and grant cleanup. Remove the stopped
container and its unused handoff volume. Preserve the SQLite volume and
make an offline backup before changing versions.

The rehearsal keeps image IDs, candidate history, an OS package and notice
inventory, and the JVM CycloneDX inventory under `build/oci`. The service
image retains the bundle's licence, notices and manifest in `/opt/pulse`,
the JRE legal files and Ubuntu package documentation. Review these before
redistribution. The log records base digests, elapsed time, image size and
per-launch JVM memory high-water marks.

To roll back, check that the retained local image ID resolves with
`docker image inspect "$previous"`. Run that full SHA-256 ID with
`--pull=never`, fresh handoff storage and a copy of its matching backup.
Retest the authenticated read before reconnecting clients. The rehearsal
selects a previous image ID after testing a second labelled image with
the same JVM bytes. It checks rollback with fresh in-memory state only.
It establishes neither cross-version database compatibility nor a registry
manifest digest.

## Local evidence for #45

[PR #55](https://github.com/Ocelle-HQ/ocelle-pulse/pull/55) records an
88.5-second rootless Docker rehearsal on Linux x64 using the verified JVM
bundle from [13ab652](https://github.com/Ocelle-HQ/ocelle-pulse/tree/13ab652a71ceb140e37b75e7ca9ae99378e4f1c3).
The client observed six, ten and six busy sessions. Restart recovered all
ten sessions. The storage outage, recovery, permission and shutdown
checks passed. The local image IDs below distinguish two labels on the
same JVM bytes. No image was published.

| Image | Local ID |
| --- | --- |
| Candidate | `sha256:12583c5810947619a0165d2bcf59d02c1514b55aff23df0031083713a79aac42` |
| Fallback | `sha256:5d6261b04dca0be7968623f5fe96c3e1f0060cfff4fcb8054310b1f949371fac` |

The PR does not establish the executed tool revision, full harness hashes
or Docker version. Keep these unknowns distinct from the runtime revision.
See also the [separate native comparison](native.md#local-evidence-for-44).
