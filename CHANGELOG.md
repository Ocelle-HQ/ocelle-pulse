# Changelog

## Unreleased

- **Pulse now counts only sessions with fresh evidence that they are available (#3).** An idle session can still hold work or wait for permission. Either condition keeps it out of the available count, as does a missing or expired signal.

- **Local presence now survives a restart with SQLite (#5).** Reopening a store keeps the last committed revision and rechecks expiry before reporting availability.

- **Readers now get session state and the available count at the same revision (#4).** The in-memory store rejects competing writes at a stale revision and reconciles expiry before returning a snapshot.
