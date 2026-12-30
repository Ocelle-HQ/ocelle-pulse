# Ocelle Pulse

Pulse is a local-first service for observing coding agent sessions. It aims to answer which sessions are present, what they are doing, and which work they hold. A quiet terminal alone cannot establish availability.

## Status

The public Java 25 build supports [authenticated local snapshots](docs/snapshot.md) and [revision notifications](docs/live-updates.md). Try the [ten-session office example](examples/office/README.md) with `./gradlew :pulse-local:officeDemo`. On Linux x64, [verify and run the supervised Quarkus service](docs/release.md) or [rehearse the bounded preview](docs/distribution.md). The [project charter](.kittify/charter/charter.md) records the boundaries for contributors.

## Development

Use Spec Kitty CLI 3.2.7 for mission work. Install the pinned tool in an isolated environment with `pipx install spec-kitty-cli==3.2.7` and run `spec-kitty charter bundle validate --json` from this checkout. Local agent configuration stays out of Git. The public build must work without private dependencies.

## Licensing

Ocelle Pulse is licensed under the [European Union Public Licence 1.2](LICENSE) (EUPL-1.2). Spec Kitty generated scaffolding includes material under the [MIT license](LICENSES/Spec-Kitty-MIT.txt). The Gradle wrapper is distributed under [Apache-2.0](LICENSES/Gradle-Apache-2.0.txt).

## Build and verification

Use JDK 25 and Python 3. Run these tasks at the repository root.

| Command | Evidence |
| --- | --- |
| `./gradlew validate` | Repository policy, wrapper digest declaration and JSON parsing |
| `./gradlew verify` | JUnit, jqwik, ArchUnit and JaCoCo line and branch thresholds |
| `./gradlew assure` | Verification plus assembly |
| `./gradlew deep -Ptries=5000` | Extended property checks |
| `BASE_SHA=origin/main ci/check-tools.sh` | Linux x86-64 workflow lint and OpenAPI validation and compatibility |

The [v2 snapshot and event API](contracts/openapi/v2/presence.yaml) uses [revision notifications](contracts/events/v2/presence-changed.json). A trusted host can bind [local producers](docs/observations.md) for [Claude Code](docs/claude.md), [Codex CLI](docs/codex.md) or [Gemini CLI](docs/gemini.md). Read work links through the [Spec Kitty](docs/kitty-claims.md) and [Spec Kit](docs/spec-kit-links.md) host queries. The Linux launcher includes only the optional Claude receiver. Follow [the backlog](https://github.com/Ocelle-HQ/ocelle-pulse/issues/2) for implementation status.

## Maintainer setup

Use standard public runners. Set a metered Actions spending limit in billing where available. Builds use Gradle lockfiles and SHA-256 verification. Review upstream provenance before accepting any regenerated verification metadata. GitHub dependency review returned HTTP 403 during bootstrap. Review dependency diffs, lockfiles and verification metadata manually. Dependabot proposes updates weekly. Keep draft builds under 5 elapsed and 10 aggregate runner minutes, ready builds under 12 and 30. Use the [CI timing report](tools/ci_minutes/README.md) to compare actual runs with these targets.

Import the public project into SonarQube Cloud, confirm the organisation and project keys in `sonar-project.properties`, disable automatic analysis for CI scanning, and establish the main baseline. Configure a new-code gate with zero issues, all security hotspots reviewed, coverage at least 90% and duplication at most 3%. Set the Actions secret `SONAR_TOKEN` and variable `SONAR_ENABLED=true`. Limit write access to trusted maintainers. Require the latest verify check and review on main. Draft verification omits the remote analysis. Missing promotion evidence fails the ready build. The promotion check fails closed: it binds the analysis to the head revision, requires fresh trusted evidence, the gate conditions and zero new issues, and resolves Java types from the classpath the build exports. Coverage and duplication conditions appear from 20 new lines up; below that boundary the check still enforces the always-present set. Fork PRs run without credentials. A maintainer must review and carry a fork change onto a trusted branch for promotion. Never run untrusted code with tokens.

The weekly portability job skips previously successful revisions. The manual [release workflow](docs/release.md) rehearses on main. Publication requires a reviewed tag and environment approval. The [expiry mutation diagnostic](tools/mutation/README.md) runs separately.
