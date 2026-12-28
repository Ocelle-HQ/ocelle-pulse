# Changelog

## Unreleased

- **Pulse now counts only sessions with fresh evidence that they are available (#3).** An idle session can still hold work or wait for permission. Either condition keeps it out of the available count, as does a missing or expired signal.
