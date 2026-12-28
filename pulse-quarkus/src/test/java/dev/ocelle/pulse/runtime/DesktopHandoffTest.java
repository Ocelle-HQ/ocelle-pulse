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
            try (var reader = Files.newBufferedReader(token)) {
                CompletableFuture.runAsync(host::rotate).get(5, TimeUnit.SECONDS);
                assertThrows(SecurityException.class, () -> host.read(old));
                assertTrue(host.read(Files.readString(token)).sessions().isEmpty());
                assertEquals(old, reader.readLine());
            }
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
    void extendedRenameOnlyReplacesAnExistingOwnedGrant() throws IOException {
        Handoff.Rename standard = (source, target) -> {
            if (Files.exists(target)) {
                throw new FileSystemException("busy");
            }
            Files.move(source, target);
        };
        var calls = new AtomicInteger();
        try (var handoff = new Handoff(run(), standard, (source, target) -> {
            calls.incrementAndGet();
            Files.move(source, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        })) {
            handoff.publish(new byte[]{1});
            assertEquals(0, calls.get());
            handoff.publish(new byte[]{2});
            assertEquals(1, calls.get());
            assertArrayEquals(new byte[]{2}, Files.readAllBytes(run().resolve("read.token")));
        }
    }

    @Test
    void neverFallsBackOnFirstPublicationOrWithoutExtendedSupport() throws IOException {
        Handoff.Rename refused = (source, target) -> { throw new FileSystemException("busy"); };
        for (boolean supported : new boolean[]{true, false}) {
            Handoff.Rename fallback = supported ? (source, target) -> fail("unexpected replacement") : null;
            try (var handoff = new Handoff(run(), refused, fallback)) {
                assertThrows(FileSystemException.class, () -> handoff.publish(new byte[]{1}));
            }
            assertFalse(Files.exists(run()));
        }
    }

    @Test
    void rechecksOwnershipAfterBlockedMove() throws IOException {
        Handoff.Rename swap = (source, target) -> {
            if (Files.exists(target)) {
                Files.move(target, home.resolve("previous"));
                Files.writeString(target, "foreign");
                throw new FileSystemException("busy");
            }
            Files.move(source, target);
        };
        try (var handoff = new Handoff(run(), swap, (source, target) -> fail("foreign target"))) {
            handoff.publish(new byte[]{1});
            assertThrows(IOException.class, () -> handoff.publish(new byte[]{2}));
        }
        assertEquals("foreign", Files.readString(run().resolve("read.token")));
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
