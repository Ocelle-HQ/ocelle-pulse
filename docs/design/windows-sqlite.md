# Open a supervised SQLite store on Windows

[Pulse #68](https://github.com/Ocelle-HQ/ocelle-pulse/issues/68) addresses a Windows launch failure at 24e57a9. NTFS cannot supply the POSIX mode and Unix link count required by the Linux adapter.

## Requirements

- FR-01 Validate the canonical local directory, database, journal, WAL, shared memory and writer lock using the same Windows ownership, ACL and identity rules as the grant handoff.
- FR-02 Admit only one Windows project store per directory. Hold its exclusive writer lock until close, release on failed startup and recheck identity before subsequent operations.
- NFR-01 Keep the Linux path, schema, retention, transactional revision checks and memory behavior intact. Use a trusted parent and exclude concurrent path manipulation.

## Success criteria

- SC-01 Verify restart with synthetic sessions and reject a second Windows writer, replacement files, excessive permissions and hard links before a write.
- SC-02 Verify the offline copy, restore a new generation and confirm the original sessions. Exercise the pinned JDBC engine on native Windows separately from Linux regression tests.
