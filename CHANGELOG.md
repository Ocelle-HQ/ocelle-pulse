# Changelog

## Unreleased

- **Local producers can now submit authenticated session observations (#8).** The in-process adapter rejects unrecognized metadata before storage and allows a producer to retry without creating another revision.

- **Pulse now counts only sessions with fresh evidence that they are available (#3).** An idle session can still hold work or wait for permission. Either condition keeps it out of the available count, as does a missing or expired signal.

- **Readers now get session state and the available count at the same revision (#4).** The in-memory store rejects competing writes at a stale revision and reconciles expiry before returning a snapshot.
