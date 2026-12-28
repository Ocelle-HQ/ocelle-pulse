// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.launch;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.net.URI;
import java.net.UnixDomainSocketAddress;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.List;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

@EnabledOnOs(OS.LINUX)
class PulseTest {
    private static final String RUN = "--run-dir";
    private static final String TTL = "--seconds";
    private static final String OPT_IN = "--claude";
    private static final String FILE = "connection.properties";
    private static final String SOCKET = "claude.sock";

    @TempDir
    Path parent;

    @Test
    void rejectsUnboundedOrAmbiguousLaunches() {
        for (String[] args : List.of(new String[0], new String[]{RUN}, new String[]{RUN, TTL}, new String[]{OPT_IN},
                new String[]{RUN, "x", "--unknown"}, new String[]{RUN, "x", TTL, "0"},
                new String[]{RUN, "x", TTL, "901"}, new String[]{RUN, "x", TTL},
                new String[]{RUN, "x", TTL, "invalid"}, new String[]{RUN, "x", OPT_IN, OPT_IN},
                new String[]{RUN, "x", RUN, "y"}, new String[]{RUN, "x", TTL, "2", TTL, "3"})) {
            assertThrows(IllegalArgumentException.class, () -> Pulse.Options.parse(args));
        }
        assertEquals(900, Pulse.Options.parse(RUN, "x").seconds());
        assertEquals(3, Pulse.Options.parse(TTL, "3", RUN, "x", OPT_IN).seconds());
    }

    private static HttpRequest.Builder request(Path root) throws IOException {
        var connection = new Properties();
        try (var input = Files.newInputStream(root.resolve(FILE))) {
            connection.load(input);
        }
        var uri = URI.create(connection.getProperty("uri"));
        assertEquals("127.0.0.1", uri.getHost());
        assertEquals("/v2/presence", uri.getPath());
        assertNull(uri.getQuery());
        return HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(2))
                .header("Authorization", "Bearer " + connection.getProperty("token"));
    }

    private static String snapshot(HttpClient client, Path root) throws IOException, InterruptedException {
        var response = client.send(request(root).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode());
        return response.body();
    }

    @Test
    void defaultsToPrivateLoopbackWithNoCollector() throws Exception {
        var dir = parent.resolve("local");
        try (var service = Pulse.start(Pulse.Options.parse(RUN, dir.toString()));
             var client = HttpClient.newHttpClient()) {
            assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(dir)));
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(dir.resolve(FILE))));
            assertFalse(Files.exists(dir.resolve(SOCKET)));
            var uri = request(dir).build().uri();
            var unauthenticated = client.send(HttpRequest.newBuilder(uri).build(), HttpResponse.BodyHandlers.discarding());
            assertEquals(401, unauthenticated.statusCode());
            assertTrue(snapshot(client, dir).contains("\"sessions\":[]"));
        }
        assertFalse(Files.exists(dir));
    }

    @Test
    void existingDirectoryAndReplacedFileAreNeverOverwrittenOrRemoved() throws Exception {
        var dir = parent.resolve("existing");
        var options = Pulse.Options.parse(RUN, dir.toString());
        var file = dir.resolve(FILE);
        try (var service = Pulse.start(options)) {
            assertThrows(FileAlreadyExistsException.class, () -> Pulse.start(options));
            var other = Files.writeString(parent.resolve("other"), "keep");
            Files.delete(file);
            Files.createSymbolicLink(file, other);
        }
        assertTrue(Files.isSymbolicLink(file));
        assertEquals("keep", Files.readString(file));
    }

    @Test
    void boundedLaunchRemovesItsResources() throws Exception {
        var dir = parent.resolve("short");
        Pulse.main(new String[]{RUN, dir.toString(), TTL, "1"});
        assertFalse(Files.exists(dir));
    }

    @Test
    void socketStartupFailureRollsBackPrivateDirectory() {
        var dir = parent.resolve("x".repeat(120));
        assertThrows(IllegalStateException.class, () -> Pulse.main(new String[]{RUN, dir.toString(), OPT_IN}));
        assertFalse(Files.exists(dir));
    }

    @Test
    void interruptedServicePreservesUnrelatedEntries() throws Exception {
        var dir = parent.resolve("interrupted");
        var thread = Thread.ofPlatform().start(() -> Pulse.main(new String[]{RUN, dir.toString(), TTL, "30"}));
        try {
            var deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
            while (!Files.exists(dir.resolve(FILE)) && System.nanoTime() < deadline) {
                Thread.sleep(25);
            }
            Files.writeString(dir.resolve("other"), "keep");
        } finally {
            thread.interrupt();
            assertTrue(thread.join(Duration.ofSeconds(5)));
        }
        assertFalse(Files.exists(dir.resolve(FILE)));
        assertEquals("keep", Files.readString(dir.resolve("other")));
    }

    private static void send(Path dir, String message) throws IOException {
        try (var socket = SocketChannel.open(UnixDomainSocketAddress.of(dir.resolve(SOCKET)))) {
            var bytes = StandardCharsets.UTF_8.encode(message);
            while (bytes.hasRemaining()) {
                socket.write(bytes);
            }
        }
    }

    @Test
    void optInToleratesAnIncompletePeerAndProjectsOnlyOneBoundedRecord() throws Exception {
        var dir = parent.resolve("hooks");
        try (var service = Pulse.start(Pulse.Options.parse(RUN, dir.toString(), OPT_IN));
             var client = HttpClient.newHttpClient();
             var stalled = SocketChannel.open(UnixDomainSocketAddress.of(dir.resolve(SOCKET)))) {
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(dir.resolve(SOCKET))));
            assertTrue(stalled.isConnected());
            var start = "SessionStart\t" + "1".repeat(32) + "\n";
            send(dir, "");
            send(dir, start.strip());
            send(dir, start + start);
            send(dir, "x".repeat(99));
            send(dir, start);
            long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
            String body;
            do {
                body = snapshot(client, dir);
                if (body.contains("\"revision\":1")) {
                    break;
                }
                Thread.sleep(25);
            } while (System.nanoTime() < deadline);
            assertTrue(body.contains("\"revision\":1"));
            assertTrue(body.contains("\"liveness\":\"live\""));
            assertFalse(body.contains("1".repeat(32)));
        }
        assertFalse(Files.exists(dir));
    }
}
