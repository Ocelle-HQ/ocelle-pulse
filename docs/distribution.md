# Rehearse a Linux installation

Build the in-memory local service from a clean public checkout on Linux x64 with JDK 25, Bash, Python 3.10+ and the Gradle wrapper. Use a user-owned directory. The first build resolves verified Maven artifacts. The second runs offline. Neither build publishes a release.

```sh
tools/release/rehearse.sh
```

The rehearsal runs assurance and creates a JVM ZIP twice. Both the archive SHA-256 and the provenance statement must match. It checks a modified copy and an incorrect source revision, then unpacks two copies in temporary directories, switches A → B → A and verifies an unauthorized request, an authorized empty snapshot and shutdown each time. This checks replacement and rollback of the same candidate. It cannot prove compatibility across two published versions.

## Inspect and install

The output in `build/distribution` contains an archive named for its Gradle version and commit prefix, SHA256SUMS and an unsigned in-toto statement linking the digest to the source revision. The archive includes a CycloneDX inventory of JVM libraries, EUPL-1.2 text, Jackson notices, a source link, the optional Claude Code hooks and usage guides. Supply Java and Python separately. No database or inference runtime is bundled.

Obtain the expected digest and full commit ID from a trusted source independent of the download. For a rehearsal use the output of your own clean build. An unsigned statement and checksum from the same untrusted directory cannot establish publisher identity. From the corresponding trusted source checkout on Linux run the following with the archive path and verification values already set.

```sh
python3 -B tools/release/bundle.py --verify "$archive" "$expected_sha256" "$expected_commit"
mkdir -m 700 "$new_slot"
unzip -q "$archive" -d "$new_slot"
cd "$new_slot"
java -cp 'lib/*' dev.ocelle.pulse.launch.Pulse --run-dir "$new_slot/run" --seconds 300
```

Keep provenance.json beside the ZIP for verification. The launcher needs loopback only. Follow [local service operation](local-service.md) for private credential handoff, optional collection, expiry and cleanup. The process starts empty after replacement. It cannot restore a previous process's sessions or credentials.

## Upgrade and rollback

Verify each candidate independently. Extract to a new directory. Stop the old process and confirm the private runtime directory is gone. Start the new version with a fresh runtime directory and reconnect using its new grant and snapshot. If it fails, stop it and start the previous verified slot with a fresh directory. Remove retired hooks, runtime directories and installation slots under the owner's control. Keep no handoff files in archives.

## Release boundary

The read-only workflow rehearses dispatches and tags. A tag must point to a main ancestor before the rehearsal can retain the candidate as a short-lived Actions artifact. There is no publishing credential or package upload. Review the exact main revision, tag, artifact digest and provenance before any separate release decision. A future release needs a reviewed version, a trusted publication channel, signed provenance and a cross-version rollback check. Never distribute a snapshot as a stable release.

## Verify with external networking disabled

The ordinary smoke test uses only loopback but leaves the machine's network configuration unchanged. On a Linux test host that permits unprivileged user and network namespaces, run this from the same source checkout after rehearsal. Only the loopback interface should appear. Failure to create the namespace means network isolation has not been tested.

```sh
unshare --user --map-root-user --net sh -c 'ip link set lo up && ip -brief address && python3 -B tools/release/smoke.py'
```
