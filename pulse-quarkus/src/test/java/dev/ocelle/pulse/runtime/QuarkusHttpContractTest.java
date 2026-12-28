// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.runtime;

import static org.junit.jupiter.api.Assertions.*;

import dev.ocelle.pulse.application.Presence;
import dev.ocelle.pulse.application.PresenceQueries;
import dev.ocelle.pulse.domain.Observation;
import dev.ocelle.pulse.domain.Observation.Signal;
import dev.ocelle.pulse.domain.Session.Key;
import dev.ocelle.pulse.sqlite.SQLiteStore;
import dev.ocelle.pulse.testing.PresenceHttpContract;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.OptionalLong;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.junit.jupiter.api.io.TempDir;

/** Use a real child JVM and the public SQLite adapter. There are no fixture routes in the service. */
class QuarkusHttpContractTest extends PresenceHttpContract {
    @TempDir Path home;

    @Override
    protected Host open(PresenceQueries queries, String project, Instant expiresAt, InstantSource clock) {
        return new Packaged(home, project);
    }

    private static final class Packaged implements Host {
        private static final Pattern PORT = Pattern.compile("Listening on: http://127[.]0[.]0[.]1:(\\d+)");
        private final Path home;
        private final String project;
        private final String token;
        private final Presence writer;
        private Process process;
        private int port;

        Packaged(Path home, String project) {
            this.home = home;
            this.project = project;
            writer = new Presence(new SQLiteStore(home.resolve("presence.db"), Duration.ofMinutes(1)));
            token = launch();
        }

        private String launch() {
            var log = home.resolve("output");
            var run = home.resolve("run");
            var builder = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                    "--enable-native-access=ALL-UNNAMED", "-jar", System.getProperty("pulse.test.jar"))
                    .directory(home.toFile()).redirectErrorStream(true).redirectOutput(log.toFile());
            var env = builder.environment();
            env.keySet().removeIf(k -> k.startsWith("PULSE_"));
            env.put("PULSE_PROJECT", project);
            env.put("PULSE_STORE", "sqlite");
            env.put("PULSE_DATA_DIR", home.toString());
            env.put("PULSE_RUN_DIR", run.toString());
            env.put("PULSE_API", "true");
            try {
                process = builder.start();
                return awaitGrant(run, log);
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(interrupted);
            }
        }

        private String awaitGrant(Path run, Path log) throws IOException, InterruptedException {
            boolean ready = false;
            try {
                long start = System.nanoTime();
                while (process.isAlive() && System.nanoTime() - start < TimeUnit.SECONDS.toNanos(15)) {
                    var matcher = PORT.matcher(Files.readString(log));
                    if (matcher.find()) {
                        port = Integer.parseInt(matcher.group(1));
                        String grant = Files.readString(run.resolve("read.token"));
                        ready = true;
                        return grant;
                    }
                    Thread.sleep(50);
                }
                throw new AssertionError("Packaged listener failed to start");
            } finally {
                if (!ready) {
                    process.destroyForcibly();
                }
            }
        }

        @Override public int port() { return port; }
        @Override public String token() { return token; }

        @Override
        public void observe(Presence ignored, Signal signal) {
            Instant now = Instant.now();
            var event = new Observation("source", signal.name(), OptionalLong.empty(), now, now.plusSeconds(60), signal);
            writer.observe(writer.snapshot(project, now).position(),
                    new Key(project, "runtime", "session", "incarnation"), event, now);
        }

        @Override
        public void invalidateGrant() {
            close();
            assertFalse(token.equals(launch()), "Restart reused a grant");
        }

        @Override
        public void close() {
            process.destroy();
            try {
                assertTrue(process.waitFor(10, TimeUnit.SECONDS));
                assertFalse(Files.exists(home.resolve("run")));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(interrupted);
            } finally {
                if (process.isAlive()) {
                    process.destroyForcibly();
                }
            }
        }
    }
}
