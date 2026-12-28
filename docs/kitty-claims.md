# Read a Spec Kitty work claim

A trusted native host can ask which live session holds a work package. Two missions may each contain WP01. Pulse keeps those links separate and never changes the lane, releases a claim or completes a task.

## Source and trust boundary

Use **spec-kitty-cli 3.2.7** exactly. The supported read is the successful JSON output of the following command, with the mission slug supplied by a trusted project registry.

```sh
spec-kitty --version
spec-kitty agent tasks status --mission "$mission" --json
```

The host verifies the version, project and exit status, then supplies a bounded UTF-8 response to `KittyClaims.Report.read`. Pulse runs no command, reads no mission files and stores no shell PID, label, title, path or raw output. Keep output ephemeral and outside logs. The board may include private metadata. The separate mission lifecycle summary does not identify a session.

The CLI reports the lane and agent, yet it supplies no stable Pulse session incarnation or claim token. A historical implementer, shared profile, shell PID or process name cannot establish a link. The trusted launcher must separately attest a current binding to the exact project, mission, work package and session incarnation. Use a fresh, complete set of bindings for that same status capture. Discard old bindings on reassignment or release even if the lane stays active. If the launcher cannot establish continuity, supply an empty list. Never derive a binding from a display name.

## Host query

Use `dev.ocelle.pulse.kitty.KittyClaims` with the same nondecreasing clock as the presence queries. Project, mission, provider, session and incarnation IDs are opaque 32-character lowercase hexadecimal tokens. Map the mission ID to the expected CLI slug inside the trusted host only. Work packages use WP followed by two or three digits.

```java
var work = new KittyClaims.Work(projectId, missionId, "WP01");
var binding = KittyClaims.open(projectId, grantExpiry, clock, presenceQueries, latestReports::get);
var report = KittyClaims.Report.read(work, expectedSlug, verifiedVersion, statusBytes, capturedAt, claims);
latestReports.put(work, report);
var link = binding.endpoint().query(binding.permit(), work);
```

Keep the permit and session keys inside the authorized native host. The lookup must return the latest report for that work item, replacing it on each successful read and invalidating it on failure. A grant is valid only for its own endpoint and project, strictly before expiry. The query also checks the grant after external reads. No HTTP endpoint changes.

| Result | Meaning |
| --- | --- |
| CONFIRMED | One distinct current binding and a matching live session in the project snapshot |
| UNRESOLVED | No supported active row or explicit link, a release, a malformed response, or unavailable input |
| STALE | Expired or uncertain evidence, absent session, or ended incarnation |
| AMBIGUOUS | More than one distinct current candidate |

Only CONFIRMED includes a session key. A grant or project mismatch denies the query. A turn ending leaves the work lane alone. Session expiry or termination removes confirmation without changing the source. This link is separate from the assignment and availability observations.

## Compatibility and fixtures

The adapter accepts at most 256 KiB. It checks `mission_slug`, `total_wps`, and unique work package IDs in `work_packages`. Only an `in_progress` row with a nonblank agent, `is_stale=false` and `stale.status=fresh` qualifies. Other lanes remain unconfirmed, including review or historical ownership. Both the board and launcher evidence must be less than 30 seconds old. Each claim's own deadline also applies.

The [active](../contracts/fixtures/kitty/current.json) and [released](../contracts/fixtures/kitty/released.json) fixtures are reduced projections of two pinned CLI reads. They substitute synthetic mission and agent names and omit unrelated fields. The active row had role implementer. The done row still named an agent with role reviewer. Compare field names, types, WP ID, lane and staleness with the command output before supporting another release.

The 3.2.7 probe used disposable project copies. SHA-256 manifests over all mission files before and after the read matched for both the active mission (14 files) and the completed mission (16 files). Run `./gradlew :pulse-local:test --tests '*KittyClaimsTest' --max-workers=2` to exercise the published fixtures, release, grant expiry, missing evidence, unsupported versions and competing sessions without installing the CLI.
