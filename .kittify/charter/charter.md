# Ocelle Pulse charter

## Project intent

Ocelle Pulse supplies local-first agent presence to developer tools. Keep session liveness, activity, assignment and availability distinct. Only a confirmed live, idle, unassigned session can count as available. An expired observation means unknown. A finished turn never completes a work item.

## Languages frameworks

Use Java 25, Gradle and dev.ocelle.pulse. Apply domain-driven design, hexagonal architecture and CQRS. Keep the domain independent of frameworks and I/O. Use ports for runtime and workflow integrations. Separate write decisions from read projections. Start with one store.

## Testing requirements

Test invariants with deterministic time, example and property tests. Exercise duplicate and late events, expiry, concurrency and session termination. Share conformance tests across storage adapters. Add regression tests for defects. Use mutation tests as diagnostics only.

## Quality gates

Require passing CI, the SonarQube Cloud quality gate and zero new issues of any severity. Review every new security hotspot. Target at least 90 percent new code coverage and at most 3 percent duplication. No blanket suppression, silent acceptance or gate weakening.

## Review policy

Require focused review before merge. Review API compatibility, migrations, trust boundaries, dependency verification and CI cost for relevant changes.

## Performance targets

Target five minutes elapsed and ten runner-minutes for draft PRs, twelve minutes elapsed and thirty runner-minutes for ready PRs. Measure both. Cancel superseded PR runs. Use standard public GitHub-hosted runners and bounded jobs.

## Deployment constraints

Build independently from public inputs under EUPL-1.2. Start local with loopback-only access and authenticated ingestion. Keep distributed storage out of the public build. Review licensing before distributing extensions.

## Documentation policy

Keep OpenAPI, event schemas and examples here until a public contract artifact can replace them without private dependencies. Update public contributor guidance with behavior changes. Record architectural decisions in the Ocelle docs repository.

## Risk boundaries

Collect allowlisted metadata only. Exclude prompt and transcript content, credentials, command arguments, paths and source text. Preserve uncertainty when correlation is ambiguous. Never pass secrets to untrusted builds. Keep Spec Kitty and Spec Kit authoritative for work status.

## Amendment process

Propose charter changes by pull request with rationale and migration impact. Regenerate and validate the bundle. Obtain maintainer review before adoption.

## Exception policy

Require a documented justification, narrow scope, owner and expiry for exceptions. Review false positives. Do not waive genuine new issues to merge.
