# Align JVM archive member naming

[Pulse #61](https://github.com/Ocelle-HQ/ocelle-pulse/issues/61) gives operators a consistent member naming contract when switching between the preview and supervised bundles.

## Requirements

- FR-01 Accept the canonical relative POSIX names produced by both Linux builders while retaining independent format checks.
- FR-02 Apply the same naming rules before extraction and test identical inputs against both verifiers.
- NFR-01 Keep archive layouts, CLI interfaces, digest, provenance and inventory checks intact. Keep long rehearsals outside routine CI.

## Success criteria

- SC-01 Both current builders produce accepted archives.
- SC-02 The same noncanonical spelling fails in both formats without creating an extraction directory. Existing smoke checks still pass.
