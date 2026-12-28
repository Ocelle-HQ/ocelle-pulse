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

    private final RunFiles files;
    private final SnapshotServer server;
    private final ClaudeReceiver receiver;

    private Pulse(RunFiles files, SnapshotServer server, ClaudeReceiver receiver) {
        this.files = files;
        this.server = server;
        this.receiver = receiver;
    }

    static String id() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    static Pulse start(Options options) throws IOException, GeneralSecurityException {
        var clock = Clock.systemUTC();
        var expiry = clock.instant().plusSeconds(options.seconds());
        var presence = new Presence(new MemoryStore(Duration.ofMinutes(1)));
        var project = id();
        var files = new RunFiles(options.directory());
        SnapshotServer server = null;
        ClaudeReceiver receiver = null;
        try {
            server = new SnapshotServer((scope, ignored) -> {
                synchronized (presence) {
                    return presence.snapshot(scope, clock.instant());
                }
            }, project, expiry, clock);
            if (options.claude()) {
                receiver = new ClaudeReceiver(presence, clock, project, expiry, options.directory(), files);
            }
            files.publish(server);
            return new Pulse(files, server, receiver);
        } catch (IOException | GeneralSecurityException | RuntimeException failure) {
            new Pulse(files, server, receiver).close();
            throw failure;
        }
    }

    @Override
    public synchronized void close() {
        if (receiver != null) {
            receiver.close();
        }
        if (server != null) {
            server.close();
        }
        files.close();
    }

    /** Serialize shutdown with handoff creation so a signal cannot orphan the grant. */
    private static final class Launch implements AutoCloseable {
        private Pulse service;

        synchronized void open(Options options) throws IOException, GeneralSecurityException {
            service = start(options);
        }

        @Override
        public synchronized void close() {
            if (service != null) {
                service.close();
                service = null;
            }
        }
    }

    public static void main(String[] args) {
        try {
            var options = Options.parse(args);
            var launch = new Launch();
            var shutdown = Thread.ofPlatform().unstarted(launch::close);
            synchronized (launch) {
                Runtime.getRuntime().addShutdownHook(shutdown);
                try {
                    launch.open(options);
                } catch (IOException | GeneralSecurityException | RuntimeException error) {
                    Runtime.getRuntime().removeShutdownHook(shutdown);
                    throw error;
                }
            }
            try (launch) {
                Thread.sleep(Duration.ofSeconds(options.seconds()));
            } finally {
                Runtime.getRuntime().removeShutdownHook(shutdown);
            }
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        } catch (IOException | GeneralSecurityException | RuntimeException failure) {
            throw new IllegalStateException("Cannot launch local service. Usage " + USAGE);
        }
    }
}
