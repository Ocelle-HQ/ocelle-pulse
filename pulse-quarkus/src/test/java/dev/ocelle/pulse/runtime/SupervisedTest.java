// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.runtime;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SupervisedTest {
    private static final String RUN = "PULSE_RUN_DIR";
    private static final String DATA = "PULSE_DATA_DIR";
    private static final String PROJECT = "PULSE_PROJECT";
    private static final String MODE = "PULSE_STORE";
    @TempDir Path home;
    private Instant now = Instant.EPOCH;

    private Path run() {
        return home.resolve("runtime");
    }

    private Path file() {
        return run().resolve("read.token");
    }

    private Map<String, String> memory() {
        return Map.of(RUN, run().toString(), PROJECT, "example", MODE, "memory");
    }

    private Supervised open() {
        return Supervised.open(memory(), () -> now);
    }

    private void rejected(Map<String, String> settings, java.time.InstantSource clock, String expected) {
        var failure = assertThrows(IllegalStateException.class, () -> Supervised.open(settings, clock));
        assertEquals(expected, failure.getMessage());
        assertNull(failure.getCause());
        assertEquals(0, failure.getSuppressed().length);
        assertFalse(Files.exists(run()));
    }

    @Test
    void reportsOnlyConfirmedConfigurationErrors() {
        String invalid = "Cannot start Pulse host [invalid-configuration]";
        rejected(Map.of(PROJECT, "private-project-marker"), () -> now, invalid);
        var settings = new HashMap<>(memory());
        settings.put(MODE, "private-mode-marker");
        rejected(settings, () -> now, invalid);
        settings.put(MODE, "memory");
        settings.put(DATA, "private-data-marker");
        rejected(settings, () -> now, invalid);
        rejected(memory(), () -> { throw new IllegalArgumentException("private-clock-marker"); },
                "Cannot start Pulse host");
    }

    @Test
    void distinguishesAtomicMoveRefusalFromOrdinaryIoWithoutPrivatePaths() {
        var refusal = new AtomicMoveNotSupportedException("private-source", "private-target", "private-reason");
        var failure = Supervised.unavailable(refusal);
        assertEquals("Cannot start Pulse host [unsupported-capability]", failure.getMessage());
        assertNull(failure.getCause());
        var other = Supervised.unavailable(new IOException("private-reason", refusal));
        assertEquals("Cannot start Pulse host", other.getMessage());
        assertNull(other.getCause());
    }

    @Test
    void distinguishesUnsupportedOperationsAndCleansUpAfterLateFailure() {
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        rejected(memory(), () -> {
            if (calls.incrementAndGet() == 1) {
                return now;
            }
            throw new UnsupportedOperationException("private-clock-marker");
        }, "Cannot start Pulse host [unsupported-capability]");
        assertEquals(2, calls.get());
    }

    @Test
    void renewsBeyondPreviewAndRevokesAtExclusiveBoundary() throws IOException {
        var host = open();
        String grant = Files.readString(file());
        try (host) {
            assertTrue(grant.matches("[a-zA-Z0-9_-]{43}"));
            assertEquals(PosixFilePermissions.fromString("rw-------"), Files.getPosixFilePermissions(file()));
            var position = host.read(grant).position();
            for (int i = 0; i < 16; ++i) {
                now = now.plusSeconds(60);
                host.rotate();
                String revoked = grant;
                assertThrows(SecurityException.class, () -> host.read(revoked));
                grant = Files.readString(file());
                assertEquals(position, host.read(grant).position());
            }
            now = now.plusSeconds(120);
            String expired = grant;
            assertThrows(SecurityException.class, () -> host.read(expired));
            now = Instant.EPOCH;
            assertThrows(SecurityException.class, () -> host.read(expired));
        }
        assertFalse(Files.exists(run()));
        String stale = grant;
        assertThrows(SecurityException.class, () -> host.read(stale));
        try (var next = open()) {
            assertThrows(SecurityException.class, () -> next.read(stale));
        }
    }

    @Test
    void scopedReadsSurviveSqliteRestartWithFreshAuthority() throws IOException {
        var settings = new HashMap<>(memory());
        settings.put(MODE, "sqlite");
        settings.put(DATA, home.toString());
        var first = new Bootstrap(Bootstrap.queries());
        assertThrows(SecurityException.class, () -> first.read("probe"));
        first.start(settings, () -> now);
        var token = Files.readString(file());
        var snapshot = first.read(token);
        first.stop();
        assertThrows(SecurityException.class, () -> first.read(token));
        var second = new Bootstrap(Bootstrap.queries());
        second.start(settings, () -> now);
        try {
            assertThrows(SecurityException.class, () -> second.read(token));
            assertEquals(snapshot, second.read(Files.readString(file())));
        } finally {
            second.stop();
        }
    }

    @Test
    void rejectsMissingOrInvalidSettingsAndNeverReusesDirectory() throws IOException {
        var settings = new HashMap<>(memory());
        settings.put(PROJECT, "/not-a-project");
        assertThrows(IllegalStateException.class, () -> Supervised.open(settings, () -> now));
        settings.remove(PROJECT);
        assertTrue(Supervised.configured(settings));
        assertThrows(IllegalStateException.class, () -> Supervised.open(settings, () -> now));
        settings.put(PROJECT, "project");
        settings.put(MODE, "sqlite");
        assertThrows(IllegalStateException.class, () -> Supervised.open(settings, () -> now));
        settings.put(MODE, "memory");
        settings.put(RUN, "relative");
        assertThrows(IllegalStateException.class, () -> Supervised.open(settings, () -> now));
        Files.createDirectory(run());
        Files.writeString(file(), "existing");
        assertEquals("Cannot start Pulse host", assertThrows(IllegalStateException.class, this::open).getMessage());
        assertEquals("existing", Files.readString(file()));
        Files.delete(file());
        Files.delete(run());
        Files.setPosixFilePermissions(home, PosixFilePermissions.fromString("rwxr-x---"));
        assertThrows(IllegalStateException.class, this::open);
        Files.setPosixFilePermissions(home, PosixFilePermissions.fromString("rwx------"));
        settings.put(RUN, home.resolve("./runtime").toString());
        assertThrows(IllegalStateException.class, () -> Supervised.open(settings, () -> now));
        assertFalse(Files.exists(run()));
    }

    @Test
    void failedRotationRevokesWithoutDeletingForeignFile() throws IOException {
        try (var host = open()) {
            var token = Files.readString(file());
            assertThrows(SecurityException.class, () -> host.read(null));
            assertThrows(SecurityException.class, () -> host.read("invalid"));
            Files.move(file(), home.resolve("old"));
            Files.writeString(file(), "replacement");
            assertThrows(IllegalStateException.class, host::rotate);
            assertThrows(SecurityException.class, () -> host.read(token));
            host.rotate();
        }
        assertEquals("replacement", Files.readString(file()));
    }

    @Test
    void replacedRuntimeDirectoryIsPreserved() throws IOException {
        try (var host = open()) {
            Files.move(run(), home.resolve("old"));
            Files.createDirectory(run());
            assertThrows(IllegalStateException.class, host::rotate);
        }
        assertTrue(Files.isDirectory(run()));
    }

    @Test
    void invalidDeadlineDuringStartupRollsBackDirectory() {
        assertThrows(IllegalStateException.class, () -> Supervised.open(memory(), () -> Instant.MAX));
        assertFalse(Files.exists(run()));
    }
}
