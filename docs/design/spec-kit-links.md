# Resolve explicit Spec Kit task links

[Pulse #13](https://github.com/Ocelle-HQ/ocelle-pulse/issues/13) builds on the [atomic store](atomic-store.md). Follow the [Pulse charter](../../.kittify/charter/charter.md).

## Requirements

- FR-01 Probe a named released Spec Kit version and document feature discovery and task conventions with synthetic fixtures.
- FR-02 Scope links to an authorized project, feature and task. Confirm an association only with explicit evidence identifying one session incarnation.
- FR-03 Expose links to an authorized host query. Preserve uncertainty when evidence is missing. Task completion and liveness are independent.
- NFR-01 Keep domain code independent of infrastructure. Use synthetic metadata, deterministic time and the existing coverage and quality gates. Exclude hosted services and workflow ownership changes.

## Success criteria

- SC-01 Distinguish repeated task IDs across features. Exercise malformed and duplicate fixtures and isolation between sessions.
- SC-02 Compare against a generated feature and verify unchanged inputs. Check that unchecked tasks do not infer assignments and checked tasks cannot end sessions.
