// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.sqlite;

import dev.ocelle.pulse.domain.Observation;
import dev.ocelle.pulse.domain.Session.Key;
import dev.ocelle.pulse.domain.Sessions.Entry;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;

final class EvidenceRows {
    private EvidenceRows() {}

    static final String CREATE = """
            CREATE TABLE evidence(project TEXT NOT NULL REFERENCES projects(project),
                provider TEXT NOT NULL, session_id TEXT NOT NULL, incarnation TEXT NOT NULL,
                source TEXT NOT NULL, event_id TEXT NOT NULL, sequence INTEGER,
                observed TEXT NOT NULL, expires TEXT NOT NULL, signal TEXT NOT NULL,
                replay INTEGER NOT NULL CHECK(replay IN (0,1)), earliest TEXT NOT NULL,
                latest TEXT NOT NULL, conflict INTEGER NOT NULL CHECK(conflict IN (0,1))) STRICT
            """;
    private static final String COLUMNS = """
            project, provider, session_id, incarnation, source, event_id, sequence,
            observed, expires, signal, replay, earliest, latest, conflict
            """;
    private static final String SELECT = "SELECT " + COLUMNS + " FROM evidence";
    static final String VALIDATE = SELECT + " LIMIT 0";

    static List<Entry> read(Connection db, String project) throws SQLException {
        var result = new ArrayList<Entry>();
        try (var select = db.prepareStatement(SELECT + " WHERE project=?")) {
            select.setString(1, project);
            try (var row = select.executeQuery()) {
                while (row.next()) {
                    var key = new Key(project, row.getString(2), row.getString(3), row.getString(4));
                    long value = row.getLong(7);
                    var sequence = row.wasNull() ? OptionalLong.empty() : OptionalLong.of(value);
                    var event = new Observation(row.getString(5), row.getString(6), sequence,
                            Instant.parse(row.getString(8)), Instant.parse(row.getString(9)),
                            Observation.Signal.valueOf(row.getString(10)));
                    result.add(new Entry(key, event, row.getBoolean(11), Instant.parse(row.getString(12)),
                            Instant.parse(row.getString(13)), row.getBoolean(14)));
                }
            }
        }
        return result;
    }

    static void replace(Connection db, String project, List<Entry> entries) throws SQLException {
        try (var delete = db.prepareStatement("DELETE FROM evidence WHERE project=?");
             var add = db.prepareStatement("INSERT INTO evidence(" + COLUMNS + ") VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
            delete.setString(1, project);
            delete.executeUpdate();
            for (var entry : entries) {
                var event = entry.event();
                add.setString(1, project);
                add.setString(2, entry.key().provider());
                add.setString(3, entry.key().sessionId());
                add.setString(4, entry.key().incarnation());
                add.setString(5, event.source());
                add.setString(6, event.eventId());
                add.setObject(7, event.sequence().isPresent() ? event.sequence().getAsLong() : null);
                add.setString(8, event.observedAt().toString());
                add.setString(9, event.expiresAt().toString());
                add.setString(10, event.signal().name());
                add.setBoolean(11, entry.replay());
                add.setString(12, entry.earliest().toString());
                add.setString(13, entry.latest().toString());
                add.setBoolean(14, entry.conflict());
                add.addBatch();
            }
            add.executeBatch();
        }
    }
}
