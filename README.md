# Ocelle Pulse

Pulse is a local-first service for observing coding agent sessions. It aims to answer which sessions are present, what they are doing, and which work they hold. A quiet terminal alone cannot establish availability.

## Status

Bootstrap. The public build uses Java 25 and Gradle. No released agent integrations or production API yet. The [project charter](.kittify/charter/charter.md) records the boundaries for contributors.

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

The [draft snapshot](contracts/openapi/v1/presence.yaml) and [event schema](contracts/events/v1/presence-changed.json) describe intended interfaces. The example domain rule exercises the quality checks. Follow [the backlog](https://github.com/Ocelle-HQ/ocelle-pulse/issues/2) for implementation status.

## Maintainer setup

Use standard public runners. Set a metered Actions spending limit in billing where available. Builds use Gradle lockfiles and SHA-256 verification. Review upstream provenance before accepting any regenerated verification metadata. GitHub's dependency graph has no Gradle support, so dependency-review cannot run on this repository; dependency changes are reviewed through pull-request review of the diff, with weekly grouped Dependabot proposals, lockfiles, verification metadata and SonarCloud SCA covering integrity and known vulnerabilities. Keep draft builds under 5 elapsed and 10 aggregate runner minutes, ready builds under 12 and 30. These are targets, not measured guarantees.

Import the public project into SonarQube Cloud, confirm the organisation and project keys in `sonar-project.properties`, disable automatic analysis for CI scanning, and establish the main baseline. Configure a new-code gate with zero issues, all security hotspots reviewed, coverage at least 90% and duplication at most 3%. Set the Actions secret `SONAR_TOKEN` and variable `SONAR_ENABLED=true`. Limit write access to trusted maintainers. Require the latest verify check and review on main. Draft verification omits the remote analysis. Missing promotion evidence fails the ready build. Fork PRs run without credentials. A maintainer must review and carry a fork change onto a trusted branch for promotion. Never run untrusted code with tokens.

The weekly portability job skips previously successful revisions. Tag builds rehearse reproducibility only. Publishing binaries, advisory PIT runs and full adapter conformance follow the corresponding deliveries. No production service is published by this scaffold.
