# Ocelle Pulse

Pulse is a local-first service for observing coding agent sessions. It aims to answer which sessions are present, what they are doing, and which work they hold. A quiet terminal alone cannot establish availability.

## Status

Bootstrap. The public build uses Java 25 and Gradle. No released agent integrations or production API yet. The [project charter](.kittify/charter/charter.md) records the boundaries for contributors.

## Development

Use Spec Kitty CLI 3.2.7 for mission work. Install the pinned tool in an isolated environment with `pipx install spec-kitty-cli==3.2.7` and run `spec-kitty charter bundle validate --json` from this checkout. Local agent configuration stays out of Git. The public build must work without private dependencies.

## Licensing

Ocelle Pulse is licensed under the [European Union Public Licence 1.2](LICENSE) (EUPL-1.2). Spec Kitty generated scaffolding includes material under the [MIT license](LICENSES/Spec-Kitty-MIT.txt). The Gradle wrapper is distributed under [Apache-2.0](LICENSES/Gradle-Apache-2.0.txt).
