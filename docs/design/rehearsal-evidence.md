# Bind native and OCI evidence to the tools used

[Pulse #60](https://github.com/Ocelle-HQ/ocelle-pulse/issues/60) lets a reviewer distinguish the tested runtime from the checkout used to run a packaging rehearsal.

## Requirements

- FR-01 Link historical native and OCI results from both guides. Distinguish recorded hashes from unverified script revisions and document the limits of each run.
- FR-02 Record runtime and tool revisions separately with fingerprints, platform, versions, sanitized invocation, timing, outcome and output identity. Flag missing evidence as inconclusive and detect changed inputs.
- NFR-01 Keep both targets opt-in, avoid personal data and preserve existing rollback and publication boundaries.

## Success criteria

- SC-01 Reviewers can find both historical results and identify unknowns.
- SC-02 Offline fixtures distinguish matching, changed and incomplete evidence without building native code or images.
