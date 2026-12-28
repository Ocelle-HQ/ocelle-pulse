// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.sqlite;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;

/** A Windows project host owns the writer slot across short-lived JDBC connections. */
final class DatabaseLease implements AutoCloseable {
    @FunctionalInterface
    interface Identity {
        String read(Path path) throws IOException;
    }

    private record Entry(Path path, Identity identity, String original) {
        Entry(Path path, Identity identity) throws IOException {
            this(path, identity, identity.read(path));
        }

        void verify() throws IOException {
            if (!original.equals(identity.read(path))) {
                throw new IOException("Replaced store entry");
            }
        }
    }

    private final Entry directory;
    private final Entry marker;
    private final Entry database;
    private final FileChannel channel;
    private final FileLock lock;

    private DatabaseLease(Entry directory, Entry marker) throws IOException {
        this.directory = directory;
        this.marker = marker;
        channel = FileChannel.open(marker.path(), StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
        boolean acquired = false;
        try {
            lock = channel.tryLock();
            if (lock == null) {
                throw new IOException("Store already open");
            }
            directory.verify();
            marker.verify();
            checkSidecars();
            database = file(directory.path().resolve("presence.db"), marker.identity());
            acquired = true;
        } finally {
            if (!acquired) {
                channel.close();
            }
        }
    }

    static DatabaseLease acquire(Path home, Identity folder, Identity file) throws IOException {
        var directory = new Entry(home, folder);
        return new DatabaseLease(directory, file(home.resolve("presence.lock"), file));
    }

    private static Entry file(Path path, Identity identity) throws IOException {
        if (Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) {
            Files.createFile(path);
        }
        return new Entry(path, identity);
    }

    Path database() {
        return database.path();
    }

    private void checkSidecars() throws IOException {
        for (String name : List.of("presence.db-journal", "presence.db-wal", "presence.db-shm")) {
            var entry = directory.path().resolve(name);
            if (!Files.notExists(entry, LinkOption.NOFOLLOW_LINKS)) {
                marker.identity().read(entry);
            }
        }
    }

    void verify() {
        try {
            if (!lock.isValid()) {
                throw new IOException("Writer lock unavailable");
            }
            directory.verify();
            marker.verify();
            database.verify();
            checkSidecars();
        } catch (IOException | RuntimeException failure) {
            throw new IllegalStateException("Cannot verify presence store");
        }
    }

    @Override
    public void close() {
        try {
            // Closing the owning channel also releases the operating system lock.
            channel.close();
        } catch (IOException failure) {
            throw new IllegalStateException("Cannot release presence store");
        }
    }
}
