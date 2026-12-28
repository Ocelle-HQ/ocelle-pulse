// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.sqlite;

import static org.junit.jupiter.api.Assertions.*;

import dev.ocelle.pulse.application.Presence;
import dev.ocelle.pulse.application.Snapshot;
import dev.ocelle.pulse.domain.Observation;
import dev.ocelle.pulse.domain.Observation.Signal;
import dev.ocelle.pulse.domain.Session.Key;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

class ProjectStoreTest {
    private static final String PROJECT = "demo";
    private static final String OTHER = "other";
    private static final String DATABASE = "presence.db";
    private static final Instant NOW = Instant.EPOCH;
    private static final Instant EXPIRY = NOW.plusSeconds(10);
    private static final Duration WINDOW = Duration.ofMinutes(1);

    @TempDir Path directory;

    @BeforeEach
    void preparePrivateDirectory() throws Exception {
        if (File.separatorChar == '\\') {
            directory = Files.createDirectory(directory.resolve("private data")).toRealPath();
            var owner = Files.getOwner(directory).getName();
            configureAcl("/inheritance:r", "/grant:r", owner + ":(OI)(CI)F");
        }
    }

    private void configureAcl(String... arguments) throws Exception {
        var tool = Path.of(System.getenv("SystemRoot"), "System32", "icacls.exe");
        var builder = new ProcessBuilder(tool.toString(), directory.toString());
        builder.command().addAll(List.of(arguments));
        var process = builder.redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        try {
            assertTrue(process.waitFor(10, TimeUnit.SECONDS));
            assertEquals(0, process.exitValue());
        } finally {
            process.destroyForcibly();
        }
    }

    private ProjectStore disk(String project, Instant now) {
        return ProjectStore.open(project, "sqlite", directory, WINDOW, now);
    }

    private Snapshot populate(ProjectStore store) {
        var presence = new Presence(store);
        var position = presence.snapshot(PROJECT, NOW).position();
        var key = new Key(PROJECT, "runtime", "one", "a");
        for (Signal signal : List.of(Signal.START, Signal.IDLE, Signal.UNASSIGNED, Signal.CLEAR)) {
            var event = new Observation("source", signal.name(), OptionalLong.empty(), NOW, EXPIRY, signal);
            position = presence.observe(position, key, event, NOW);
        }
        var snapshot = presence.snapshot(PROJECT, NOW);
        assertEquals(1, snapshot.availableCount());
        return snapshot;
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledOnOs(org.junit.jupiter.api.condition.OS.LINUX)
    void unsupportedFilesystemRetainsOnlyTheCapabilitySignal() throws IOException {
        var archive = directory.resolve("private-marker.zip");
        try (var fs = java.nio.file.FileSystems.newFileSystem(archive, java.util.Map.of("create", "true"))) {
            var root = Files.createDirectory(fs.getPath("/private-marker"));
            var error = assertThrows(ProjectStore.UnsupportedStorage.class,
                    () -> ProjectStore.open(PROJECT, "sqlite", root, WINDOW, NOW));
            assertEquals("Cannot open presence store", error.getMessage());
            assertNull(error.getCause());
            assertFalse(Files.exists(root.resolve(DATABASE)));
        }
    }

    @Test
    void memoryRevokesRetainedPortsAndStartsFresh() {
        var memory = ProjectStore.open(PROJECT, "memory", null, WINDOW, NOW);
        var reader = new Presence(memory);
        Snapshot saved;
        try (memory) {
            saved = populate(memory);
        }
        memory.close();
        assertThrows(IllegalStateException.class, () -> reader.snapshot(PROJECT, NOW));
        var position = saved.position();
        assertThrows(IllegalStateException.class, () -> memory.commit(position, NOW, ignored -> true));
        try (var fresh = ProjectStore.open(PROJECT, "memory", null, WINDOW, NOW)) {
            var snapshot = fresh.reconcile(PROJECT, NOW);
            assertTrue(snapshot.sessions().isEmpty());
            assertEquals(0, snapshot.position().revision());
            assertNotEquals(saved.position().generation(), snapshot.position().generation());
        }
    }

    @Test
    void restartAndOfflineRestorePreserveCommittedStateAndReevaluateExpiry() throws IOException, SQLException {
        Snapshot saved;
        try (var first = disk(PROJECT, NOW)) {
            saved = populate(first);
        }
        var file = directory.resolve(DATABASE);
        var backup = Files.copy(file, directory.resolve("backup.db"));
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + backup.toUri().toASCIIString());
             var statement = db.createStatement();
             var check = statement.executeQuery("PRAGMA integrity_check")) {
            assertTrue(check.next());
            assertEquals("ok", check.getString(1));
            assertFalse(check.next());
        }
        try (var reopened = disk(PROJECT, NOW)) {
            assertEquals(saved, reopened.reconcile(PROJECT, NOW));
        }
        try (var expired = disk(PROJECT, EXPIRY)) {
            assertThrows(IllegalArgumentException.class, () -> expired.reconcile(PROJECT, NOW));
            var current = expired.reconcile(PROJECT, EXPIRY);
            assertEquals(saved.position().next(), current.position());
            assertEquals(0, current.availableCount());
        }
        Files.copy(backup, file, StandardCopyOption.REPLACE_EXISTING);
        var replacement = UUID.randomUUID();
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + file.toUri().toASCIIString());
             var update = db.prepareStatement("UPDATE pulse SET generation=? WHERE id=1")) {
            update.setString(1, replacement.toString());
            assertEquals(1, update.executeUpdate());
        }
        try (var restored = disk(PROJECT, NOW)) {
            var current = restored.reconcile(PROJECT, NOW);
            assertEquals(saved.sessions(), current.sessions());
            assertEquals(saved.position().revision(), current.position().revision());
            assertEquals(replacement, current.position().generation());
        }
    }

    @Test
    void scopeIsCheckedBeforeReadingOrInvokingAChange() {
        Snapshot saved;
        try (var first = disk(PROJECT, NOW)) {
            saved = populate(first);
        }
        var foreign = saved.position();
        try (var other = disk(OTHER, NOW)) {
            assertTrue(other.reconcile(OTHER, NOW).sessions().isEmpty());
            assertThrows(IllegalArgumentException.class, () -> other.reconcile(PROJECT, NOW));
            assertThrows(IllegalArgumentException.class,
                    () -> other.commit(foreign, NOW, ignored -> fail("Change invoked")));
        }
    }

    private static void rejected(String project, String mode, Path path, Duration window) {
        var error = assertThrows(IllegalStateException.class,
                () -> ProjectStore.open(project, mode, path, window, NOW));
        assertEquals("Cannot open presence store", error.getMessage());
        assertNull(error.getCause());
    }

    @Test
    void selectionIsExplicitAndChecksConfigurationBeforeCreatingAFile() {
        rejected(PROJECT, null, null, WINDOW);
        rejected(PROJECT, "unknown", directory, WINDOW);
        rejected(PROJECT, "memory", directory, WINDOW);
        rejected(PROJECT, "sqlite", null, WINDOW);
        rejected(PROJECT, "sqlite", directory, WINDOW.negated());
        rejected(" ", "sqlite", directory, WINDOW);
        rejected(PROJECT, "sqlite", Path.of("relative"), WINDOW);
        rejected(PROJECT, "sqlite", directory.resolve("missing"), WINDOW);
        assertTrue(Files.notExists(directory.resolve(DATABASE)));
    }

    @Test
    void refusesToInitializeThroughAHardLink() throws IOException {
        var target = Files.createFile(directory.resolve("unrelated"));
        Files.createLink(directory.resolve(DATABASE), target);
        rejected(PROJECT, "sqlite", directory, WINDOW);
        assertEquals(0, Files.size(target));
        rejected(PROJECT, "sqlite", target, WINDOW);
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void rejectsSecondWriterBeforeChangingState() {
        try (var first = disk(PROJECT, NOW)) {
            var before = populate(first);
            assertThrows(IllegalStateException.class, () -> disk(PROJECT, EXPIRY));
            assertEquals(before, first.reconcile(PROJECT, NOW));
        }
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void rejectsNonInheritablePrivateDirectoryBeforeCreatingFiles() throws Exception {
        configureAcl("/grant:r", Files.getOwner(directory).getName() + ":F");
        rejected(PROJECT, "sqlite", directory, WINDOW);
        assertTrue(Files.notExists(directory.resolve(DATABASE)));
        assertTrue(Files.notExists(directory.resolve("presence.lock")));
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void rejectsSharedDirectoriesLinksAndBrokenDatabases() throws IOException {
        var shared = Files.createDirectory(directory.resolve("shared"));
        Files.setPosixFilePermissions(shared, PosixFilePermissions.fromString("rwxr-xr-x"));
        rejected(PROJECT, "sqlite", shared, WINDOW);
        var alias = Files.createSymbolicLink(directory.resolve("alias"), directory);
        rejected(PROJECT, "sqlite", alias, WINDOW);
        var file = directory.resolve(DATABASE);
        var target = directory.resolve("missing.db");
        Files.createSymbolicLink(file, target);
        rejected(PROJECT, "sqlite", directory, WINDOW);
        assertTrue(Files.notExists(target));
        Files.delete(file);
        Files.writeString(file, "unrecognized database");
        rejected(PROJECT, "sqlite", directory, WINDOW);
        assertEquals("unrecognized database", Files.readString(file));
    }
}
