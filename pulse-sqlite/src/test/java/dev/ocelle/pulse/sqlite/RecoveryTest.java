// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.sqlite;

import static org.junit.jupiter.api.Assertions.*;

import dev.ocelle.pulse.application.Presence;
import dev.ocelle.pulse.application.Snapshot;
import dev.ocelle.pulse.domain.Observation;
import dev.ocelle.pulse.domain.Observation.Signal;
import dev.ocelle.pulse.domain.Session.Key;
import dev.ocelle.pulse.domain.Session.Liveness;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.OptionalLong;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RecoveryTest {
    private static final Duration WINDOW = Duration.ofMinutes(1);
    private static final Instant NOW = Instant.EPOCH;
    private static final Instant LIMIT = NOW.plusSeconds(10);
    private static final String PROJECT = "demo";
    private static final Key KEY = new Key(PROJECT, "runtime", "one", "a");
    private static final String VERSION = "PRAGMA user_version";

    @TempDir Path directory;

    private Path file() {
        return directory.resolve("local presence.db");
    }

    private Presence open() {
        return new Presence(new SQLiteStore(file(), WINDOW));
    }

    private String sql(String statement) throws SQLException {
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + file().toUri().toASCIIString());
             var command = db.createStatement()) {
            if (command.execute(statement)) {
                try (var row = command.getResultSet()) {
                    return row.getString(1);
                }
            }
            return "";
        }
    }

    private static Observation event(Signal signal, long sequence) {
        return new Observation("source", signal.name(), OptionalLong.of(sequence), NOW, LIMIT, signal);
    }

    private Snapshot ready() {
        var presence = open();
        var position = presence.snapshot(PROJECT, NOW).position();
        for (Signal signal : List.of(Signal.START, Signal.IDLE, Signal.UNASSIGNED, Signal.CLEAR)) {
            position = presence.observe(position, KEY, event(signal, 4), NOW);
        }
        var snapshot = presence.snapshot(PROJECT, NOW);
        assertEquals(1, snapshot.availableCount());
        return snapshot;
    }

    @Test
    void persistsAcrossASeparateJvmAndReconcilesSilentExpiry() throws Exception {
        var before = ready();
        var java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        var child = new ProcessBuilder(java, "--enable-native-access=ALL-UNNAMED", "-cp",
                System.getProperty("pulse.test.classpath"), RestartProbe.class.getName(),
                file().toString(), before.position().generation().toString()).inheritIO().start();
        try {
            assertTrue(child.waitFor(15, TimeUnit.SECONDS));
            assertEquals(0, child.exitValue());
        } finally {
            child.destroyForcibly();
        }
        var expired = open().snapshot(PROJECT, LIMIT);
        assertEquals(before.position().next(), expired.position());
        assertEquals(0, expired.availableCount());
        assertEquals(Liveness.UNKNOWN, expired.sessions().get(KEY).liveness());
    }

    public static final class RestartProbe {
        public static void main(String[] args) {
            var presence = new Presence(new SQLiteStore(Path.of(args[0]), WINDOW));
            var previous = presence.snapshot(PROJECT, NOW);
            assertEquals(args[1], previous.position().generation().toString());
            assertEquals(4, previous.position().revision());
            var expired = presence.snapshot(PROJECT, LIMIT);
            assertEquals(0, expired.availableCount());
            var receipt = presence.observe(expired.position(), KEY, event(Signal.CLEAR, 4), LIMIT);
            assertEquals(expired.position(), receipt);
        }
    }

    @Test
    void aReopenedWriterPreservesOrderingAndTerminalState() {
        var first = ready();
        var other = open();
        var busy = event(Signal.BUSY, 1);
        assertEquals(first.position(), other.observe(first.position(), KEY, busy, NOW));
        var end = open().observe(first.position(), KEY, event(Signal.END, 2), NOW);
        var stale = first.position();
        assertThrows(ConcurrentModificationException.class, () -> other.observe(stale, KEY, busy, NOW));
        assertEquals(end, open().observe(end, KEY, event(Signal.HEARTBEAT, 5), NOW));
        assertEquals(Liveness.ENDED, open().snapshot(PROJECT, NOW).sessions().get(KEY).liveness());
    }

    @Test
    void interruptedCheckpointReplacementRollsBackBeforeRetry() throws SQLException {
        var position = ready().position();
        var presence = open();
        var busy = event(Signal.BUSY, 5);
        sql("""
                CREATE TRIGGER interrupt BEFORE INSERT ON evidence
                WHEN NEW.signal='BUSY' BEGIN SELECT RAISE(ABORT,'interrupt'); END
                """);
        assertThrows(IllegalStateException.class, () -> presence.observe(position, KEY, busy, NOW));
        sql("DROP TRIGGER interrupt");
        var recovered = open().snapshot(PROJECT, NOW);
        assertEquals(position, recovered.position());
        assertEquals(1, recovered.availableCount());
        assertEquals(position.next(), open().observe(position, KEY, busy, NOW));
        assertEquals(0, open().snapshot(PROJECT, NOW).availableCount());
    }

    @Test
    void upgradesPopulatedV1AfterAnInterruptedMigration() throws SQLException {
        var before = ready();
        assertEquals("3.55.0", sql("SELECT sqlite_version()"));
        sql("DROP INDEX evidence_project");
        sql("ALTER TABLE pulse DROP COLUMN replay_window");
        sql("ALTER TABLE projects DROP COLUMN start_floor");
        sql("PRAGMA user_version=1");
        sql("CREATE TRIGGER stop BEFORE UPDATE ON pulse BEGIN SELECT RAISE(ABORT,'interrupt'); END");
        assertThrows(IllegalStateException.class, this::open);
        assertEquals("1", sql(VERSION));
        assertEquals("0", sql("SELECT count(*) FROM pragma_table_info('pulse') WHERE name='replay_window'"));
        sql("DROP TRIGGER stop");
        assertEquals(before, open().snapshot(PROJECT, NOW));
        assertEquals("2", sql(VERSION));
    }

    @Test
    void refusesUnknownOrDamagedDatabases() throws SQLException {
        sql("CREATE TABLE unrelated(id INTEGER)");
        assertThrows(IllegalStateException.class, this::open);
        sql("PRAGMA user_version=99");
        assertThrows(IllegalStateException.class, this::open);
        assertEquals("99", sql(VERSION));
        sql("PRAGMA user_version=2");
        assertThrows(IllegalStateException.class, this::open);
    }

    @Test
    void refusesMissingEvidenceOrChangedReplayHorizon() throws SQLException {
        ready();
        var file = file();
        var other = WINDOW.plusSeconds(1);
        var negative = Duration.ofSeconds(-1);
        assertThrows(IllegalArgumentException.class, () -> new SQLiteStore(file, negative));
        assertThrows(IllegalStateException.class, () -> new SQLiteStore(file, other));
        sql("DELETE FROM evidence");
        var presence = open();
        assertThrows(IllegalStateException.class, () -> presence.snapshot(PROJECT, NOW));
        sql("DELETE FROM pulse");
        assertThrows(IllegalStateException.class, this::open);
    }

    @Test
    void retriesCannotReviveAnIncarnationAfterTerminalEvidenceIsPurged() throws SQLException {
        var before = ready();
        open().observe(before.position(), KEY, event(Signal.END, 5), NOW);
        var now = LIMIT.plus(WINDOW).plusNanos(1);
        var purged = open().snapshot(PROJECT, now);
        assertTrue(purged.sessions().isEmpty());
        assertEquals("0", sql("SELECT count(*) FROM evidence"));
        var old = event(Signal.START, 4);
        assertEquals(purged.position(), open().observe(purged.position(), KEY, old, now));
        var beat = new Observation("runtime", "beat", OptionalLong.empty(), now, now.plusSeconds(5), Signal.HEARTBEAT);
        var delayed = new Observation("runtime", "late", OptionalLong.empty(), now.minusNanos(1),
                now.plusSeconds(5), Signal.START);
        assertEquals(purged.position(), open().observe(purged.position(), KEY, beat, now));
        assertEquals(purged.position(), open().observe(purged.position(), KEY, delayed, now));
        assertEquals(purged, open().snapshot(PROJECT, now));
        var next = new Key(PROJECT, "runtime", "one", "b");
        var fresh = new Observation("runtime", "fresh", OptionalLong.empty(), now, now.plusSeconds(5), Signal.START);
        assertEquals(purged.position().next(), open().observe(purged.position(), next, fresh, now));
    }

    @Test
    void boundedReplayPurgesStaleFactsOnReconciliation() throws SQLException {
        ready();
        var now = LIMIT.plus(WINDOW).plusNanos(1);
        var snapshot = open().snapshot(PROJECT, now);
        assertTrue(snapshot.sessions().isEmpty());
        assertEquals("0", sql("SELECT count(*) FROM evidence"));
    }
}
