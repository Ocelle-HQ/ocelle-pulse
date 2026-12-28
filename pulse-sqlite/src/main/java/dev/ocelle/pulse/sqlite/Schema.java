// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.sqlite;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.UUID;

final class Schema {
    private Schema() {}

    static UUID prepare(Connection db, Duration window) throws SQLException {
        try (var sql = db.createStatement()) {
            int version;
            try (var row = sql.executeQuery("PRAGMA user_version")) {
                version = row.getInt(1);
            }
            if (version == 0) {
                try (var existing = sql.executeQuery("SELECT count(*) FROM sqlite_schema")) {
                    if (existing.getInt(1) != 0) {
                        throw new SQLException("Unrecognized database");
                    }
                }
                sql.executeUpdate("CREATE TABLE pulse(id INTEGER PRIMARY KEY CHECK(id=1), generation TEXT NOT NULL) STRICT");
                try (var create = db.prepareStatement("INSERT INTO pulse VALUES(1, ?)")) {
                    create.setString(1, UUID.randomUUID().toString());
                    create.executeUpdate();
                }
                sql.executeUpdate("""
                        CREATE TABLE projects(project TEXT PRIMARY KEY, revision INTEGER NOT NULL,
                            evaluated TEXT NOT NULL, records INTEGER NOT NULL) STRICT
                        """);
                sql.executeUpdate(EvidenceRows.CREATE);
                sql.execute("PRAGMA user_version=1");
                version = 1;
            }
            if (version == 1) {
                sql.executeUpdate("ALTER TABLE pulse ADD COLUMN replay_window TEXT");
                sql.executeUpdate("ALTER TABLE projects ADD COLUMN start_floor TEXT NOT NULL DEFAULT '-1000000000-01-01T00:00:00Z'");
                try (var set = db.prepareStatement("UPDATE pulse SET replay_window=? WHERE id=1")) {
                    set.setString(1, window.toString());
                    set.executeUpdate();
                }
                sql.executeUpdate("CREATE INDEX evidence_project ON evidence(project)");
                sql.execute("PRAGMA user_version=2");
            } else if (version != 2) {
                throw new SQLException("Unsupported schema version");
            }
            sql.executeQuery("SELECT project, revision, evaluated, records, start_floor FROM projects LIMIT 0").close();
            sql.executeQuery(EvidenceRows.VALIDATE).close();
            return generation(db, window);
        }
    }

    static UUID generation(Connection db, Duration window) throws SQLException {
        try (var query = db.createStatement();
             var row = query.executeQuery("SELECT generation, replay_window FROM pulse WHERE id=1")) {
            if (!row.next() || !window.toString().equals(row.getString(2))) {
                throw new SQLException("Missing identity or incompatible replay window");
            }
            return UUID.fromString(row.getString(1));
        }
    }
}
