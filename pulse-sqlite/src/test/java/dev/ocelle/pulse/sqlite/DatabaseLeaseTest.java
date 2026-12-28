// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.sqlite;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

@EnabledOnOs(OS.LINUX)
class DatabaseLeaseTest {
    @TempDir Path home;

    private static String identity(Path path) throws IOException {
        var entry = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (entry.isSymbolicLink()) {
            throw new IOException("Unexpected link");
        }
        return entry.fileKey().toString();
    }

    private DatabaseLease acquire() throws IOException {
        return DatabaseLease.acquire(home, DatabaseLeaseTest::identity, DatabaseLeaseTest::identity);
    }

    private ProjectStore open(Instant now) {
        return ProjectStore.open("demo", "sqlite", home, Duration.ofMinutes(1), now, path ->
                DatabaseLease.acquire(path, DatabaseLeaseTest::identity, DatabaseLeaseTest::identity));
    }

    @Test
    void rejectsASecondHostBeforeReconciliationAndReleasesAfterFailedStartup() {
        var now = Instant.EPOCH;
        try (var first = open(now)) {
            var before = first.reconcile("demo", now);
            var future = now.plusSeconds(60);
            assertThrows(IllegalStateException.class, () -> open(future));
            assertEquals(before, first.reconcile("demo", now));
        }
        var past = now.minusSeconds(1);
        assertThrows(IllegalStateException.class, () -> open(past));
        try (var recovered = open(now)) {
            assertTrue(recovered.reconcile("demo", now).sessions().isEmpty());
        }
    }

    @Test
    void closingReleasesTheChannelAndInvalidatesRetainedAccess() throws IOException {
        var lease = acquire();
        try (lease) {
            lease.verify();
        }
        assertThrows(IllegalStateException.class, lease::verify);
        try (var next = acquire()) {
            next.verify();
        }
    }

    @Test
    void excludesASecondWriterAndRejectsReplacingTheDatabase() throws IOException {
        try (var lease = acquire()) {
            lease.verify();
            assertThrows(OverlappingFileLockException.class, this::acquire);
            Files.move(lease.database(), home.resolve("old"));
            Files.createFile(lease.database());
            assertThrows(IllegalStateException.class, lease::verify);
        }
        try (var reopened = acquire()) {
            reopened.verify();
        }
    }

    @Test
    void rechecksDirectoryAfterLockBeforeInitializingTheDatabase() throws IOException {
        var reads = new java.util.concurrent.atomic.AtomicInteger();
        DatabaseLease.Identity changed = path -> Integer.toString(reads.incrementAndGet());
        assertThrows(IOException.class, () -> DatabaseLease.acquire(home, changed, DatabaseLeaseTest::identity));
        assertTrue(Files.notExists(home.resolve("presence.db")));
        try (var next = acquire()) {
            next.verify();
        }
    }

    @Test
    void checksSidecarsBeforeCreatingTheDatabaseAndBeforeReuse() throws IOException {
        var journal = Files.createSymbolicLink(home.resolve("presence.db-journal"), home.resolve("missing"));
        assertThrows(IOException.class, this::acquire);
        assertTrue(Files.notExists(home.resolve("presence.db")));
        Files.delete(journal);
        try (var lease = acquire()) {
            Files.createFile(journal);
            lease.verify();
            Files.createSymbolicLink(home.resolve("presence.db-wal"), home.resolve("other"));
            assertThrows(IllegalStateException.class, lease::verify);
        }
    }
}
