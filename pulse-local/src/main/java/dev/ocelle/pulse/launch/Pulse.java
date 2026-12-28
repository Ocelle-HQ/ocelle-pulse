// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.launch;

import dev.ocelle.pulse.application.Presence;
import dev.ocelle.pulse.http.SnapshotServer;
import dev.ocelle.pulse.memory.MemoryStore;
import java.io.IOException;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Foreground Linux process. Each launch creates an isolated in-memory project. */
public final class Pulse implements AutoCloseable {
    private static final int MAX_SECONDS = 900;
    private static final String USAGE = "Pulse --run-dir NEW_DIRECTORY [--seconds 1..900] [--claude]";

    record Options(Path directory, int seconds, boolean claude) {
        static Options parse(String... args) {
            var flags = new ArrayList<>(List.of(args));
            boolean claude = flags.remove("--claude");
            var directory = take(flags, "--run-dir", "");
            int seconds = Integer.parseInt(take(flags, "--seconds", Integer.toString(MAX_SECONDS)));
            if (!flags.isEmpty() || directory.isBlank() || seconds < 1 || seconds > MAX_SECONDS) {
                throw new IllegalArgumentException(USAGE);
            }
            return new Options(Path.of(directory).toAbsolutePath(), seconds, claude);
        }

        private static String take(List<String> flags, String name, String fallback) {
            int index = flags.indexOf(name);
            if (index < 0) {
                return fallback;
            }
            flags.remove(index);
            if (index == flags.size() || flags.get(index).startsWith("--")) {
                throw new IllegalArgumentException(USAGE);
            }
            return flags.remove(index);
        }
    }

    private RunFiles files;
    private SnapshotServer server;
    private ClaudeReceiver receiver;

    private Pulse() {}

    static String id() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    static Pulse start(Options options) throws IOException, GeneralSecurityException {
        var service = new Pulse();
        try {
            service.open(options);
            return service;
        } catch (IOException | GeneralSecurityException | RuntimeException error) {
            service.close();
            throw error;
        }
    }

    private void open(Options options) throws IOException, GeneralSecurityException {
        var clock = Clock.systemUTC();
        var expiry = clock.instant().plusSeconds(options.seconds());
        var presence = new Presence(new MemoryStore(Duration.ofMinutes(1)));
        var project = id();
        files = new RunFiles(options.directory());
        server = new SnapshotServer((scope, ignored) -> {
            synchronized (presence) {
                return presence.snapshot(scope, clock.instant());
            }
        }, project, expiry, clock);
        if (options.claude()) {
            receiver = new ClaudeReceiver(presence, clock, project, expiry, options.directory(), files);
        }
        files.publish(server);
    }

    @Override
    public synchronized void close() {
        if (receiver != null) {
            receiver.close();
            receiver = null;
        }
        if (server != null) {
            server.close();
            server = null;
        }
        if (files != null) {
            files.close();
            files = null;
        }
    }

    private synchronized Thread launch(Options options) throws IOException, GeneralSecurityException {
        // Shutdown must wait until the grant is either published or rolled back.
        var shutdown = Thread.ofPlatform().unstarted(this::close);
        Runtime.getRuntime().addShutdownHook(shutdown);
        try {
            open(options);
            return shutdown;
        } catch (IOException | GeneralSecurityException | RuntimeException failure) {
            close();
            Runtime.getRuntime().removeShutdownHook(shutdown);
            throw failure;
        }
    }

    public static void main(String[] args) {
        Thread shutdown = null;
        try (var service = new Pulse()) {
            var options = Options.parse(args);
            shutdown = service.launch(options);
            Thread.sleep(Duration.ofSeconds(options.seconds()));
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        } catch (IOException | GeneralSecurityException | RuntimeException failure) {
            throw new IllegalStateException("Cannot launch local service. Usage " + USAGE);
        } finally {
            if (shutdown != null) {
                Runtime.getRuntime().removeShutdownHook(shutdown);
            }
        }
    }
}
