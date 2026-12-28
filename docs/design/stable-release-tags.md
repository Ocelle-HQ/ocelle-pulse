# Reuse the release workflow for stable version tags

[Pulse #62](https://github.com/Ocelle-HQ/ocelle-pulse/issues/62) lets maintainers publish later stable versions under the same approval policy.

## Requirements

- FR-01 Derive the build, temporary RC, archive and published version from the selected stable tag. Support v0.1.0 and v0.3.0 through one workflow.
- FR-02 Reject malformed tags, branches, mismatched versions, stale refs, missing approvals and a duplicate draft or release of the chosen version.
- NFR-01 Keep main rehearsals read-only. Preserve signing, tested bytes, rollback and per-run review.

## Success criteria

- SC-01 Rehearse a later stable version locally without changes to the first release target.
- SC-02 Offline controls distinguish stable tag dispatch from other refs and reject mismatched artifacts and unauthorized publication.
