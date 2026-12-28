# Distinguish supervised startup failures

[Pulse #71](https://github.com/Ocelle-HQ/ocelle-pulse/issues/71) lets a local supervisor decide whether to correct launch settings or check platform support. At d304d72 the same generic message covers both cases.

## Requirements

- FR-01 Report fixed categories for invalid settings, unsupported operations and otherwise unknown host startup failures. Preserve the existing generic fallback.
- FR-02 Keep private causes, paths, identifiers and grants out of supervisor output. Do not retain a usable handoff on failure.
- NFR-01 Keep successful startup, the no-settings probe, HTTP contracts and process exit behavior unchanged.

## Success criteria

- SC-01 Missing settings and a simulated unsupported operation yield distinct outcomes without a cause chain.
- SC-02 Verify the packaged host with private markers on Linux. Unexpected failures remain generic and existing entries survive startup refusal.
- SC-03 Repeat the categorized failure checks on native Windows after integrating the Windows adapters.
