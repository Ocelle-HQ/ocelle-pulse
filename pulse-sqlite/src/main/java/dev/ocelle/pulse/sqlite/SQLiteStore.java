// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.sqlite;

import dev.ocelle.pulse.application.PresenceStore;
import dev.ocelle.pulse.application.Snapshot;
import dev.ocelle.pulse.application.Snapshot.Position;
import dev.ocelle.pulse.domain.Sessions;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.ConcurrentModificationException;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Predicate;

/** Disk-backed local presence. Each operation owns one connection and one write transaction. */
public final class SQLiteStore implements PresenceStore {
    private final String url;
    private final Duration replayWindow;

    public SQLiteStore(Path file, Duration replayWindow) {
        this.url = "jdbc:sqlite:" + file.toAbsolutePath().toUri().toASCIIString();
        if (replayWindow.isNegative()) {
            throw new IllegalArgumentException("Negative replay window");
        }
        this.replayWindow = replayWindow;
        transaction(db -> Schema.prepare(db, replayWindow));
    }

    @FunctionalInterface
    private interface Operation<T> {
        T run(Connection db) throws SQLException;
    }

    private <T> T transaction(Operation<T> operation) {
        try (var db = DriverManager.getConnection(url); var statement = db.createStatement()) {
            statement.execute("PRAGMA busy_timeout = 3000");
            statement.execute("PRAGMA foreign_keys = ON");
            statement.execute("BEGIN IMMEDIATE");
            try {
                T value = operation.run(db);
                statement.execute("COMMIT");
                return value;
            } catch (SQLException | RuntimeException failure) {
                statement.execute("ROLLBACK");
                throw failure;
            }
        } catch (SQLException failure) {
            throw new IllegalStateException("SQLite operation failed", failure);
        }
    }

    @Override
    public Snapshot commit(Position expected, Instant now, Predicate<Sessions> change) {
        Objects.requireNonNull(now);
        return transaction(db -> {
            var state = load(db, expected.project(), now);
            if (!expected.equals(state.position())) {
                throw new ConcurrentModificationException("Stale presence position");
            }
            state.validateTime(now);
            var candidate = state.sessions().copy();
            if (!change.test(candidate)) {
                return state.snapshot();
            }
            // Validate project ownership before retention can discard any evidence.
            if (candidate.snapshot(now).keySet().stream().anyMatch(key -> !key.project().equals(expected.project()))) {
                throw new IllegalArgumentException("Evidence outside project");
            }
            return publish(db, expected.next(), now, candidate.checkpoint(now));
        });
    }

    @Override
    public Snapshot reconcile(String project, Instant now) {
        Objects.requireNonNull(now);
        return transaction(db -> {
            var state = load(db, project, now);
            state.validateTime(now);
            var entries = state.sessions().checkpoint(now);
            var visible = Sessions.restore(replayWindow, entries).snapshot(now);
            var position = state.position();
            if (!visible.equals(state.snapshot().sessions())) {
                position = position.next();
            }
            return publish(db, position, now, entries);
        });
    }

    private record State(Position position, Instant evaluated, Sessions sessions) {
        Snapshot snapshot() {
            return new Snapshot(position, sessions.snapshot(evaluated));
        }

        void validateTime(Instant now) {
            if (now.isBefore(evaluated)) {
                throw new IllegalArgumentException("Evaluation time moved backwards");
            }
        }
    }

    private State load(Connection db, String project, Instant now) throws SQLException {
        UUID generation = Schema.generation(db, replayWindow);
        try (var select = db.prepareStatement("SELECT revision, evaluated, records, start_floor FROM projects WHERE project=?")) {
            select.setString(1, project);
            try (var row = select.executeQuery()) {
                if (!row.next()) {
                    return new State(new Position(project, generation, 0), now, new Sessions(replayWindow));
                }
                var position = new Position(project, generation, row.getLong(1));
                var entries = EvidenceRows.read(db, project);
                if (entries.size() != row.getInt(3)) {
                    throw new SQLException("Incomplete checkpoint");
                }
                var checkpoint = new Sessions.Checkpoint(entries, Instant.parse(row.getString(4)));
                return new State(position, Instant.parse(row.getString(2)), Sessions.restore(replayWindow, checkpoint));
            }
        }
    }

    private Snapshot publish(Connection db, Position position, Instant now, Sessions.Checkpoint checkpoint)
            throws SQLException {
        var snapshot = new Snapshot(position, Sessions.restore(replayWindow, checkpoint).snapshot(now));
        try (var upsert = db.prepareStatement("""
                INSERT INTO projects(project, revision, evaluated, records, start_floor) VALUES(?, ?, ?, ?, ?)
                ON CONFLICT(project) DO UPDATE SET revision=excluded.revision,
                    evaluated=excluded.evaluated, records=excluded.records, start_floor=excluded.start_floor
                """)) {
            upsert.setString(1, position.project());
            upsert.setLong(2, position.revision());
            upsert.setString(3, now.toString());
            upsert.setInt(4, checkpoint.entries().size());
            upsert.setString(5, checkpoint.startFloor().toString());
            upsert.executeUpdate();
        }
        EvidenceRows.replace(db, position.project(), checkpoint.entries());
        return snapshot;
    }
}
