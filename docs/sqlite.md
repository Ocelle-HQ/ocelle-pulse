# Recovering local presence with SQLite

After a restart, a client can resume from the last committed revision. An expired session stops contributing to the available count even when no collector reconnects. A retained assignment records an observation only. Pulse never changes a work item.

## Using the adapter

Add the public Gradle project `pulse-sqlite` to the composition root. Pass an application-owned local path in an existing, access-restricted directory. Java 25 loads the driver's native SQLite library. For a classpath launch, enable native access for the unnamed module with `--enable-native-access=ALL-UNNAMED`.

```java
var store = new SQLiteStore(databaseFile, Duration.ofMinutes(5));
var presence = new Presence(store);
var snapshot = presence.snapshot(authorizedProject, now);
```

Supply a nondecreasing evaluation time per project. A clock rollback requires correcting the clock and retrying. Keep the replay duration unchanged across opens. Scope the project and validate incoming identifiers and timestamps before calling the application. This file contains local metadata in plaintext. Keep backups private. Map storage failures to generic client errors. Never return or log raw database exceptions, SQL, file paths or persisted values.

## Commit and expiry

Each operation opens a connection, waits up to three seconds for a lock and starts a SQLite `BEGIN IMMEDIATE` transaction before checking the generation and project revision. A stale writer must reload the snapshot before retrying. A false or failed change leaves the previous publication intact.

The checkpoint contains opaque session and source identifiers, enumerated evidence, timestamps, sequence numbers and ties. The revision and evaluation time commit with these rows. The adapter reconstructs the previous projection at that time, then reconciles the current view before returning a snapshot. A visible change advances the revision once. An accepted write can advance it even when the count stays unchanged.

Each successful publication or snapshot reconciles retention for that project. Accepted IDs expire after the configured replay period from observation. Winning facts and terminal markers remain through their latest deadline plus that period. The host must periodically reconcile dormant projects to purge expired rows. The project identifier, revision, record count, start watermark and evaluation time remain for continuity until the local database is retired.

Purging a terminal marker records one time watermark per project, without retaining its session identifier. Thereafter an unknown incarnation requires an unexpired start observed at or after that watermark. A heartbeat or delayed start cannot recreate a purged session. Collectors must therefore supply an explicit start for new sessions in that project. A terminal signal still closes an unknown incarnation out of order.

Producers must never reuse a terminated incarnation, including after its terminal marker is purged. Replaying an original observation outside the replay period fails admission. After purge the adapter cannot distinguish a newly timestamped observation bearing a reused ID from a new session. Logical deletion does not securely erase a disk or a backup.

## Upgrade, backup and recovery

1. Stop other clients before upgrade. Use the SQLite CLI's `.backup` command to copy the database to a separate private file. Run `PRAGMA integrity_check` on that copy and require `ok`. Avoid copying a live database file on its own.
2. Opening an empty database creates schema 2. A schema 1 database gains the replay duration, a project start watermark and an index for project evidence in one transaction. Schema 1 is the upgrade fixture. Choose the correct replay duration on that first open. A failed migration rolls back. Check the original schema version with `PRAGMA user_version`, fix the underlying fault and retry. Never lower a schema version manually.
3. For an interrupted write, reopen and query the project. SQLite recovers the last committed transaction. If the schema is unsupported, the generation is missing, or a checkpoint is incomplete, stop using that file. Preserve it for diagnosis. Do not initialize a new file over it.
4. To roll back, restore the verified backup to a separate file with all clients stopped. Use the compatible software version. Restoring older data loses revision continuity. Before reconnecting clients, replace the restored generation with a fresh UUID using a bound parameter in `UPDATE pulse SET generation=? WHERE id=1` inside a transaction, verify one row changed, then require a fresh snapshot. A newly created database generates its own identity.

## Verification

Run `./gradlew clean assure --max-workers=2` with JDK 25. The disk-backed store runs the shared conformance tests. Recovery tests use an independent JVM, interrupt checkpoint insertion and a populated schema upgrade, test a retry and confirm the SQLite engine reports **3.55.0**.

The driver is [Xerial sqlite-jdbc 3.55.0.0](https://github.com/xerial/sqlite-jdbc/releases/tag/3.55.0.0) under Apache-2.0. Its JAR SHA-256 is `e3c658125a6faf6399baa84bb4418c739f4eab8266be9648c0c1a0df97ec2c0f`, checked against both Xerial's release digest and Maven Central. Gradle also verifies the [POM and imported BOM metadata](../gradle/verification-metadata.xml). The test runtime stays on JUnit 5.13.4.
