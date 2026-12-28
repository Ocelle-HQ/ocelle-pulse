// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.runtime;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DesktopHandoffTest {
    @TempDir Path home;

    @BeforeEach
    void privateParent() throws Exception {
        home = home.toRealPath();
        if (java.io.File.separatorChar == '\\') {
            home = Files.createDirectory(home.resolve("private parent"));
            var utility = Path.of(System.getenv("SystemRoot"), "System32", "icacls.exe");
            var user = Files.getOwner(home).getName();
            var process = new ProcessBuilder(utility.toString(), home.toString(),
                    "/inheritance:r", "/grant:r", user + ":(OI)(CI)F")
                    .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            try {
                assertTrue(process.waitFor(10, TimeUnit.SECONDS));
                assertEquals(0, process.exitValue());
            } finally {
                process.destroyForcibly();
            }
        }
    }

    private Path run() {
        return home.resolve("desktop run");
    }

    private Supervised open(Path path) {
        return Supervised.open(Map.of("PULSE_RUN_DIR", path.toString(), "PULSE_PROJECT", "demo",
                "PULSE_STORE", "memory"), () -> Instant.EPOCH);
    }

    @Test
    void readerKeepsOldBytesWhileFreshReadsRequireNewAuthority() throws Exception {
        try (var host = open(run())) {
            Path token = run().resolve("read.token");
            String old = Files.readString(token);
            CompletableFuture<Void> rotation;
            try (var reader = Files.newBufferedReader(token)) {
                rotation = CompletableFuture.runAsync(host::rotate);
                try {
                    rotation.get(250, TimeUnit.MILLISECONDS);
                } catch (TimeoutException pending) {
                    // A concurrent Windows reader may delay the atomic move until close.
                }
                assertEquals(old, reader.readLine());
            }
            rotation.get(5, TimeUnit.SECONDS);
            assertThrows(SecurityException.class, () -> host.read(old));
            assertTrue(host.read(Files.readString(token)).sessions().isEmpty());
        }
        assertFalse(Files.exists(run()));
    }

    @Test
    void desktopCanRequestStopWithoutConsoleOrInput() throws Exception {
        var exited = new CompletableFuture<Integer>();
        try (var host = open(run())) {
            host.watchForStop(exited::complete);
            host.checkStop();
            assertFalse(exited.isDone());
            String token = Files.readString(run().resolve("read.token"));
            host.read(token);
            Files.delete(run().resolve("keep.running"));
            assertEquals(0, exited.get(5, TimeUnit.SECONDS));
            host.checkStop();
            assertThrows(SecurityException.class, () -> host.read(token));
            assertFalse(Files.exists(run()));
        }
    }

    @Test
    void leavesAnExistingMarkerIntact() throws IOException {
        var marker = run().resolve("keep.running");
        try (var host = open(run())) {
            Files.writeString(marker, "foreign");
            assertThrows(IllegalStateException.class, () -> host.watchForStop(code -> fail("unexpected exit")));
        }
        assertEquals("foreign", Files.readString(marker));
        assertFalse(Files.exists(run().resolve("read.token")));
    }

    @Test
    void refusesAliasesAndPreservesAReplacedGrant() throws IOException {
        assertThrows(IllegalStateException.class, () -> open(home.resolve(".").resolve("run")));
        Path token = run().resolve("read.token");
        try (var host = open(run())) {
            var exited = new AtomicInteger(-1);
            host.watchForStop(exited::set);
            Files.move(token, home.resolve("old"));
            Files.writeString(token, "foreign");
            assertThrows(IllegalStateException.class, host::rotate);
            assertEquals(1, exited.get());
        }
        assertEquals("foreign", Files.readString(token));
    }

    @Test
    void retriesSharingConflictsWithinBoundAndRestoresInterrupt() throws IOException {
        var attempts = new AtomicInteger();
        Handoff.Move move = () -> {
            if (attempts.incrementAndGet() == 1) {
                throw new FileSystemException("busy");
            }
        };
        Handoff.retry(move, 1);
        assertEquals(2, attempts.get());
        attempts.set(0);
        assertThrows(FileSystemException.class, () -> Handoff.retry(move, 0));
        attempts.set(0);
        Thread.currentThread().interrupt();
        try {
            assertThrows(IOException.class, () -> Handoff.retry(move, 1));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void rejectsNoncanonicalLaunchParent() {
        assertThrows(IOException.class, () -> new Handoff(home.getRoot()));
        assertThrows(IOException.class, () -> new Handoff(home.resolve("..").resolve("run")));
    }

    @Test
    void acceptsOnlyTimeTunnelingForTheSameFileDuringRename() throws IOException {
        String original = "7/123/1";
        assertEquals("7/123/2", Handoff.movedIdentity(original, "7/123/2"));
        assertThrows(IOException.class, () -> Handoff.movedIdentity(original, "8/123/1"));
        assertThrows(IOException.class, () -> Handoff.movedIdentity(original, "7/1234/1"));
        assertThrows(IOException.class, () -> Handoff.movedIdentity("unknown", "unknown2"));
        assertThrows(IOException.class, () -> Handoff.movedIdentity(original, new Object()));
        assertThrows(IOException.class, () -> Handoff.movedIdentity(new Object(), new Object()));
    }

    @Test
    void normalCloseRemovesOwnedMarker() throws IOException {
        try (var host = open(run())) {
            host.watchForStop(code -> fail("unexpected exit"));
            assertEquals(0, Files.size(run().resolve("keep.running")));
        }
        assertFalse(Files.exists(run()));
    }
}
