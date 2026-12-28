# Recovering local presence with SQLite

After a restart, a client can resume from the last committed revision. An expired session stops contributing to the available count even when no collector reconnects. A retained assignment records an observation only. Pulse never changes a work item.

## Select storage at host startup

A host that depends on `pulse-sqlite` can open one authorized project at a time through `dev.ocelle.pulse.sqlite.ProjectStore`. The current preview launcher still uses memory. The host supplies the exact mode, directory, replay window and evaluation time before admitting observations.

```java
try (var store = ProjectStore.open(authorizedProject, "sqlite", directory, Duration.ofMinutes(5), now)) {
    var presence = new Presence(store);
    var snapshot = presence.snapshot(authorizedProject, now);
    // Serve this project, then stop admission and drain calls before leaving the block.
}
```

- Use `"memory"` with a null directory for a fresh empty generation on each open.
- Use `"sqlite"` with an existing private local directory on Linux. Supply its absolute, canonical path with mode `0700`. Use a directory owned by the service account under a trusted parent. Keep other writers out, including during startup. The factory checks the directory and rejects links to the database or journal files. These checks cannot protect against concurrent file replacement. Use only a trusted filesystem.
- SQLite opens `presence.db` inside that directory. The host chooses the location independently of project IDs, requests and agent inputs. An absent database starts a new generation. Verify the expected file and generation separately before reconnecting clients after a restore.
- Open evaluates expiry and retention immediately and can migrate a database. Back up first. A failed open raises `Cannot open presence store`. Stop startup and diagnose privately. No automatic fallback occurs. A schema upgrade may already have committed before a project read fails.

The returned `PresenceStore` rejects reads and writes for other projects. Close revokes retained references, releases in-memory state and can be repeated safely. Do not call back into the store from a change function. Disk connections close after each operation. Follow the recovery steps below to restore a backup with a new generation.

## Using the adapter

Add the public Gradle project `pulse-sqlite` to the composition root. Pass an application-owned local path in an existing, access-restricted directory. Java 25 loads the driver's native SQLite library. For a classpath launch, enable native access for the unnamed module with `--enable-native-access=ALL-UNNAMED`.

```java
var store = new SQLiteStore(databaseFile, Duration.ofMinutes(5));
var presence = new Presence(store);
var snapshot = presence.snapshot(authorizedProject, now);
```

Supply a nondecreasing evaluation time per project. A clock rollback requires correcting the clock and retrying. Keep the replay duration unchanged across opens. Scope the project and validate incoming identifiers and timestamps before calling the application. This file contains local metadata in plaintext. Keep backups private. Map storage failures to generic client errors. Never return or log raw database exceptions, SQL, file paths or persisted values.

## Windows storage verification

Use Java 25 with `--enable-native-access=ALL-UNNAMED` as a standard Windows x64 user. Supply a canonical local NTFS data directory under a trusted parent. The process account must own the directory and have full control inherited by files and subdirectories. Only that account, SYSTEM and local Administrators may have access. Exclude reparse points, hard links and network locations.

A Windows `ProjectStore` holds an exclusive lock on `presence.lock` across JDBC connections. The empty marker remains after close. Leave it in place. A second host must wait until the first closes and releases the lock. Other SQLite tools do not honor this lock. Stop them before startup. Keep the directory exclusive throughout the launch.

Before each operation the host rechecks the directory, marker and database identities and validates existing journal, WAL and shared memory files. Stop the host if validation fails. Inspect the directory offline. Identity checks cannot prevent simultaneous path manipulation.

Run `.\gradlew.bat --max-workers=2 :pulse-sqlite:test` with a local NTFS temporary directory. The tests use Windows `icacls.exe` on disposable directories, verify the pinned JDBC engine, reject a second Windows host and a non-inheritable ACL, then exercise restart and offline recovery. The [packaged host rehearsal](https://github.com/Ocelle-HQ/ocelle-pulse/issues/70) remains a separate release requirement.

## Commit and expiry

Each operation opens a connection, waits up to three seconds for a lock and starts a SQLite `BEGIN IMMEDIATE` transaction before checking the generation and project revision. A stale writer must reload the snapshot before retrying. A false or failed change leaves the previous publication intact.

The checkpoint contains opaque session and source identifiers, enumerated evidence, timestamps, sequence numbers and ties. The revision and evaluation time commit with these rows. The adapter reconstructs the previous projection at that time, then reconciles the current view before returning a snapshot. A visible change advances the revision once. An accepted write can advance it even when the count stays unchanged.

Each successful publication or snapshot reconciles retention for that project. Accepted IDs expire after the configured replay period from observation. Winning facts and terminal markers remain through their latest deadline plus that period. The host must periodically reconcile dormant projects to purge expired rows. The project identifier, revision, record count, start watermark and evaluation time remain for continuity until the local database is retired.

Purging a terminal marker records one time watermark per project, without retaining its session identifier. Thereafter an unknown incarnation requires an unexpired start observed at or after that watermark. A heartbeat or delayed start cannot recreate a purged session. Collectors must therefore supply an explicit start for new sessions in that project. A terminal signal still closes an unknown incarnation out of order.

Producers must never reuse a terminated incarnation, including after its terminal marker is purged. Replaying an original observation outside the replay period fails admission. After purge the adapter cannot distinguish a newly timestamped observation bearing a reused ID from a new session. Logical deletion does not securely erase a disk or a backup.

## Clock recovery

All writers for a project share its last committed evaluation time. A
second writer with a clock far ahead can move that time into the future,
even through a snapshot read. SQLite retains it across process restarts.
The adapter rejects earlier evaluations, including the initial check
when opening the project. Correcting the fast writer's clock alone leaves
the stored time unchanged.

Stop the affected writer and correct its clock. Retry when the host clock
reaches or passes the stored evaluation time. If the wait is unacceptable,
follow the [backup recovery procedure](#upgrade-backup-and-recovery) with
a known-good backup and account for changes since that backup. Do not edit
checkpoint timestamps or advance the system clock to force expiry.

## Upgrade, backup and recovery

1. Stop other clients before upgrade. Use the SQLite CLI's `.backup` command to copy the database to a separate private file. Run `PRAGMA integrity_check` on that copy and require `ok`. Avoid copying a live database file on its own.
2. Opening an empty database creates schema 2. A schema 1 database gains the replay duration, a project start watermark and an index for project evidence in one transaction. Schema 1 is the upgrade fixture. Choose the correct replay duration on that first open. A failed migration rolls back. Check the original schema version with `PRAGMA user_version`, fix the underlying fault and retry. Never lower a schema version manually.
3. For an interrupted write, reopen and query the project. SQLite recovers the last committed transaction. If the schema is unsupported, the generation is missing, or a checkpoint is incomplete, stop using that file. Preserve it for diagnosis. Do not initialize a new file over it.
4. To roll back, restore the verified backup to a separate file with all clients stopped. Use the compatible software version. Restoring older data loses revision continuity. Before reconnecting clients, replace the restored generation with a fresh UUID using a bound parameter in `UPDATE pulse SET generation=? WHERE id=1` inside a transaction, verify one row changed, then require a fresh snapshot. A newly created database generates its own identity.

## Verification

Run `./gradlew clean assure --max-workers=2` with JDK 25. The disk-backed store runs the shared conformance tests. Recovery tests use an independent JVM, interrupt checkpoint insertion and a populated schema upgrade, test a retry and confirm the SQLite engine reports **3.55.0**.

The driver is [Xerial sqlite-jdbc 3.55.0.0](https://github.com/xerial/sqlite-jdbc/releases/tag/3.55.0.0) under Apache-2.0. Its JAR SHA-256 is `e3c658125a6faf6399baa84bb4418c739f4eab8266be9648c0c1a0df97ec2c0f`, checked against both Xerial's release digest and Maven Central. Gradle also verifies the [POM and imported BOM metadata](../gradle/verification-metadata.xml). The test runtime stays on JUnit 5.13.4.
