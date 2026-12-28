# Install the supervised Pulse service

The first target is v0.1.0 for Linux x64 and Java 25. A desktop supervisor
can start one JVM per project and connect over loopback. Java is supplied
by the host. A container engine, hosted account and external database are
unnecessary. The [bounded preview](distribution.md) remains available.
Until the tag and assets are public, use the [local rehearsal](#rehearse-without-publishing).

## Verify and extract

Use a trusted checkout of the reviewed tag, Python 3.10+ and a recent
GitHub CLI with attestation verification. Obtain the full reviewed commit
and SHA-256 from the approved Actions run summary independently of the files.
Set COMMIT and SHA256 to those values. Use a private directory on a local
filesystem. Stop on any error.

```bash
set -euo pipefail
umask 077
repo=Ocelle-HQ/ocelle-pulse
TAG=v0.1.0  # Set this to the reviewed stable tag.
test "$(git rev-parse HEAD)" = "$COMMIT"
test "$(git rev-parse "refs/tags/$TAG^{commit}")" = "$COMMIT"
parent=$(mktemp -d)
gh release download "$TAG" -R "$repo" --dir "$parent/files"
archive="$parent/files/ocelle-pulse-quarkus-${TAG#v}-${COMMIT:0:12}-linux.zip"
gh attestation verify "$archive" -R "$repo" --source-digest "$COMMIT" \
  --source-ref "refs/tags/$TAG" --signer-workflow "$repo/.github/workflows/release.yml" \
  --bundle "$parent/files/attestation.json"
python3 -B tools/quarkus/candidate.py "$parent/files" "$SHA256" "$COMMIT" --tag "$TAG" --extract "$parent/app"
```

Complete signature verification while connected. The last command also works
offline with the trusted inputs. Keep the ZIP, SHA256SUMS, provenance.json
and attestation.json together. The unsigned statement describes the archive.
The signed attestation binds the ZIP to the workflow. The extracted tree
includes SOURCE, the EUPL, library notices, a file manifest and sbom.cdx.json.
Keep the whole tree intact. Move it out of temporary storage for lasting use.

## Run locally

For a disposable foreground test, keep the parent from the previous step.
Use a fresh private runtime path on every launch.

```bash
env -i "PATH=$PATH" PULSE_API=true PULSE_PROJECT=demo PULSE_STORE=memory \
  PULSE_RUN_DIR="$parent/run" java --enable-native-access=ALL-UNNAMED \
  -jar "$parent/app/quarkus-run.jar"
```

Follow the [supervisor protocol](quarkus.md) to read the assigned IPv4
loopback port, keep the private read.token in the trusted client, request
GET /v2/presence and renew the grant each minute. Never expose a grant to
a webview, shell history or logs. Omit PULSE_API to disable HTTP. No agent
data is collected by default. Enable [a scoped producer](supervised-producers.md)
only with explicit consent.

Send SIGTERM and wait for shutdown and handoff removal. Memory state ends
with the process. For persistence set PULSE_STORE=sqlite and PULSE_DATA_DIR
to a separate existing 0700 directory. Protect the plaintext metadata.
Follow [retention, backup and recovery](sqlite.md) before upgrading. Keep
the previous verified app and its matching backup. A restore loses later
writes and needs a new generation and snapshot. Never point the preview
at the SQLite directory. To uninstall, stop the supervisor and remove its
app, downloads and owned runtime files. Retire data and backups separately
according to the project's retention requirements.

## Rehearse without publishing

Use [the Linux prerequisites](quarkus-bundle.md) in a clean checkout.

```bash
./gradlew clean assure :pulse-local:stageRuntime -PpulseVersion=0.1.0
tools/quarkus/rehearse.sh 915 --release
```

The default builds 0.1.0-rc.1 and twice builds 0.1.0 from the same source.
To check a later target locally, use the corresponding Gradle property
and pass the tag as the last argument, for example
`tools/quarkus/rehearse.sh 70 --release v0.3.0`. That short run exercises
0.3.0-rc.1 and 0.3.0 without creating a tag. Use 915 seconds for promotion. The RC
is a private version fixture. This tests the packaging transition and SQLite
restore procedure without claiming compatibility with a prior public release
or a schema migration. Expect ten sessions before upgrade, eleven after a
new write and ten after restoring the old backup. The stable service must
renew access beyond 900 seconds offline. The preview smoke runs separately.
A manual Quarkus release dispatch on main with publish unchecked runs the
same checks and retains the candidate for three days.

## Rehearse on Windows

Windows verification is pending. Before v0.1.0, require [#66](https://github.com/Ocelle-HQ/ocelle-pulse/issues/66)
and passing Linux and Windows evidence for the same revision and ZIP.
A successful Linux build or an unconfigured probe alone cannot establish
Windows support.

1. Once #67 is merged, use a successful **Quarkus release** rehearsal on
   main with publication disabled. Copy the run ID and lowercase ZIP SHA-256
   from its summary. The three-day artifact must still exist.
2. On that same main commit, dispatch **Windows package rehearsal** with
   those values. Confirm the ten-minute cap for one Windows x64 hosted job.
   Confirmation defaults off. A skipped job supplies no evidence. Use a
   new dispatch for each attempt. This workflow cannot publish.
3. The job checks the Linux run and verifies the unchanged Linux-named JVM
   ZIP with the release verifier. PowerShell provisions a temporary local
   user on the disposable VM. The supervisor rejects Administrators membership
   and requires fixed NTFS storage. The Java 25 process must listen only on
   IPv4 loopback and enforce 401, 200 and 403. Both stores must rotate with
   an open reader, reject the old grant, accept synthetic pipe input and
   stop cleanly. SQLite must restore the busy session and reject the previous
   grant and cursor. Forced cleanup fails the run.
4. Save both run links, revision, archive digest, Windows build, JDK and
   check matrix. Keep child output and grants private. Record skipped and
   missing results separately. The summary measures the worker step only.

After completion set RUN to the Windows run ID. This single-job workflow
has equal elapsed and aggregate runner minutes, including setup and cleanup.
Record each dispatch separately, including cancelled attempts. Sum runner
minutes across attempts and report the Linux rehearsal separately.

```bash
gh api "repos/Ocelle-HQ/ocelle-pulse/actions/runs/$RUN/attempts/1/jobs" --jq '
  if .total_count == 1 and .jobs[0].name == "windows" and
     .jobs[0].status == "completed" and .jobs[0].conclusion != "skipped"
  then .jobs[0] | (((.completed_at | fromdateiso8601) - (.started_at | fromdateiso8601)) / 60) as $m |
    {result: .conclusion, elapsed_minutes: $m, runner_minutes: $m}
  else error("Incomplete Windows timing") end'
```

For offline regression checks run `python3 -B -m unittest discover -s tools/quarkus`
and `pwsh -NoProfile -File tools/quarkus/test_windows.ps1`. Neither starts a Windows job.

## Publish after review

Configure the release environment for tags only with the pattern
`v*.*.*`. This coarse filter admits more than stable releases. The workflow
checks the full tag before building and again before publication. Use a
lowercase v and three decimal components without leading zeros. A snapshot,
prerelease or build suffix fails validation. The selected tag supplies the
version for the archive, modules and release lookup. Each version requires
its own approval.

1. Require green CI, CodeQL, the Sonar gate, zero new issues and independent
   review. Confirm the release environment reviewers and restrict deployment
   to version tags. Obtain explicit authorization before tagging.
2. With the selected existing stable tag at the reviewed main tip, dispatch Quarkus
   release on that tag with publish enabled. A push alone does nothing.
3. Ivoos0 or MOES-Media checks the run summary, exact source, ZIP digest and
   rehearsal evidence before approving the release environment. One approval
   is sufficient. A bypass alone supplies no reviewer evidence.
4. The publishing job signs the tested ZIP, compares staged assets, promotes
   the draft and checks a fresh download. Independently repeat the download
   and verification above. Record the run, tag, digest and results in #15.
5. On failure stop and inspect the draft or public release. Never overwrite
   an existing version. Start a fresh dispatch for an expired candidate or
   missing approval. Escalate a public mismatch before further distribution.
