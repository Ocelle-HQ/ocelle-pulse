// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.sqlite;

import dev.ocelle.pulse.application.PresenceStore;
import dev.ocelle.pulse.application.Snapshot;
import dev.ocelle.pulse.domain.Sessions;
import dev.ocelle.pulse.memory.MemoryStore;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

/** A host-owned store scoped to one authorized project. Close after draining the host. */
public final class ProjectStore implements PresenceStore, AutoCloseable {
    private final String project;
    private PresenceStore delegate;

    private ProjectStore(String project, PresenceStore delegate) {
        this.project = project;
        this.delegate = delegate;
    }

    /**
     * Choose memory with a null directory, or sqlite with a trusted, private local directory.
     * Opening reconciles the project immediately, including expiry and retention.
     */
    public static ProjectStore open(String project, String mode, Path directory, Duration replayWindow, Instant now) {
        try {
            Objects.requireNonNull(now);
            if (project.isBlank()) {
                throw new IllegalArgumentException("Missing project");
            }
            PresenceStore store = switch (mode) {
                case "memory" -> {
                    if (directory != null) {
                        throw new IllegalArgumentException("Unexpected directory");
                    }
                    yield new MemoryStore(replayWindow);
                }
                case "sqlite" -> new SQLiteStore(database(directory), replayWindow);
                default -> throw new IllegalArgumentException("Unsupported storage mode");
            };
            store.reconcile(project, now);
            return new ProjectStore(project, store);
        } catch (IOException | RuntimeException failure) {
            // Path and JDBC failures can contain private paths, SQL or persisted identifiers.
            if (failure instanceof UnsupportedOperationException) {
                throw new UnsupportedStorage();
            }
            throw new IllegalStateException("Cannot open presence store");
        }
    }

    /** Signals a missing platform operation without retaining provider details. */
    public static final class UnsupportedStorage extends IllegalStateException {
        private UnsupportedStorage() {
            super("Cannot open presence store");
        }
    }

    private static Path database(Path directory) throws IOException {
        if (!directory.equals(directory.toRealPath()) || !Files.isDirectory(directory)
                || !Files.getPosixFilePermissions(directory).equals(PosixFilePermissions.fromString("rwx------"))) {
            throw new IOException("Expected a private directory");
        }
        for (String name : List.of("presence.db", "presence.db-journal", "presence.db-wal", "presence.db-shm")) {
            var entry = directory.resolve(name);
            if (Files.notExists(entry, LinkOption.NOFOLLOW_LINKS)) {
                continue;
            }
            if (!Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS)
                    || !Integer.valueOf(1).equals(Files.getAttribute(entry, "unix:nlink", LinkOption.NOFOLLOW_LINKS))) {
                throw new IOException("Unexpected database entry");
            }
        }
        return directory.resolve("presence.db");
    }

    private PresenceStore scoped(String requested) {
        if (delegate == null) {
            throw new IllegalStateException("Presence store closed");
        }
        if (!project.equals(requested)) {
            throw new IllegalArgumentException("Unexpected project");
        }
        return delegate;
    }

    @Override
    public synchronized Snapshot commit(Snapshot.Position expected, Instant now, Predicate<Sessions> change) {
        return scoped(expected.project()).commit(expected, now, change);
    }

    @Override
    public synchronized Snapshot reconcile(String requested, Instant now) {
        return scoped(requested).reconcile(requested, now);
    }

    @Override
    public synchronized void close() {
        // SQLite connections are per operation. Release in-memory state and revoke retained ports.
        delegate = null;
    }
}
