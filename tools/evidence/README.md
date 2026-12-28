# Record a manual packaging rehearsal

Use one private record per run. Start at the root of the clean checkout
that produced the JVM ZIP. Obtain its trusted SHA-256 separately and keep
provenance.json beside it. Set ARCHIVE to the ZIP and SHA256 to the digest.
Use Python 3.10+ and Git. Set TOOLS to the absolute root of the clean
checkout containing the harness. By default both roots are the same.
Set `target=native` or `target=oci` before running the commands.

```sh
set -eu
umask 077
TOOLS=${TOOLS:-"$PWD"}
record=$(mktemp -d)
python3 -B "$TOOLS/tools/evidence/fingerprint.py" "$target" "$ARCHIVE" "$SHA256" >"$record/inputs.json"
```

Keep the record outside both checkouts. Run the corresponding guide from the
runtime root. When using external tools, prefix **every** native script
or OCI rehearsal command with `"$TOOLS/"`. Both versions must support
the same invocation. The native guest and JVM verifier use the runtime
tree's Quarkus helpers. OCI uses the tooling tree's helpers. The record
names both full revisions and fingerprints these files, the target scripts,
recipes, the evidence helper, the JVM ZIP and its provenance with SHA-256.

After the run, check the original inputs again. A reviewer can repeat this
step using the two recorded revisions and the retained JVM files.

```sh
python3 -B "$TOOLS/tools/evidence/fingerprint.py" "$target" "$ARCHIVE" "$SHA256" --check "$record/inputs.json"
```

Keep a sanitized run summary beside inputs.json. Fill every row from
observations, including failed steps. Retain the trusted record separately
from the artifacts.

| Field | What to keep |
| --- | --- |
| Context | UTC start, OS, architecture, Python version, target and whether tooling was external |
| Invocation | Commands from the guide with placeholder paths, actual duration argument, flags and any deviations |
| Tool versions | Native JDK, Gradle, GraalVM, GCC, glibc and bubblewrap, or Docker client, engine and builder |
| Inputs and outputs | Native inputs.txt, manifest SHA-256, executable and JNI digests, or both OCI base digests, client, candidate and fallback image IDs |
| Results | Exit status and elapsed seconds per build and rehearsal, checks executed, failed or skipped, first read and peak memory where measured |

Remove local paths, account names, tokens and project data before sharing.
Keep raw logs private. Missing identities, omitted fields, a failed
verification or a dirty tree make the comparison inconclusive. A changed
fingerprint invalidates the comparison. Preserve the old record and capture
a new one. Matching inputs alone cannot prove execution or a passing run.
These records are unsigned. Check the helper offline with
`python3 -B -m unittest discover -s tools/evidence`.
