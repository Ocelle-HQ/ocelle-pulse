// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.runtime;

import dev.ocelle.pulse.application.Snapshot;
import dev.ocelle.pulse.sqlite.ProjectStore;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.Base64;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Serialize grant changes and authenticated reads over one store. */
final class Supervised implements AutoCloseable {
    private static final String PROJECT_SETTING = "PULSE_PROJECT";
    private static final String STORE_SETTING = "PULSE_STORE";
    private static final String RUN_SETTING = "PULSE_RUN_DIR";
    private static final String DATA_SETTING = "PULSE_DATA_DIR";
    private static final Set<String> SETTINGS = Set.of(PROJECT_SETTING, STORE_SETTING, RUN_SETTING, DATA_SETTING);
    private final String project;
    private final ProjectStore store;
    private final Handoff handoff;
    private final InstantSource clock;
    private final SecureRandom random = new SecureRandom();
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
    private Instant observed;
    private Instant expiry;
    private byte[] current;

    private Supervised(String project, ProjectStore store, Path runtime, InstantSource clock, Instant now) throws IOException {
        this.project = project;
        this.store = store;
        this.handoff = new Handoff(runtime);
        this.clock = clock;
        observed = now;
    }

    static boolean configured(Map<String, String> env) {
        return SETTINGS.stream().anyMatch(env::containsKey);
    }

    private static String required(Map<String, String> env, String key) {
        String value = env.getOrDefault(key, "");
        if (value.isBlank()) {
            throw new IllegalArgumentException("Required host setting missing");
        }
        return value;
    }

    static Supervised open(Map<String, String> env, InstantSource clock) {
        try {
            String project = required(env, PROJECT_SETTING);
            if (!project.matches("[a-zA-Z0-9_-]{1,128}")) {
                throw new IllegalArgumentException("Invalid project");
            }
            String mode = required(env, STORE_SETTING);
            Path runtime = Path.of(required(env, RUN_SETTING));
            Path data = env.containsKey(DATA_SETTING) ? Path.of(required(env, DATA_SETTING)) : null;
            if ("sqlite".equals(mode) && data == null) {
                throw new IllegalArgumentException("Missing data directory");
            }
            var now = clock.instant();
            var store = ProjectStore.open(project, mode, data, Duration.ofMinutes(1), now);
            return start(project, store, runtime, clock, now);
        } catch (IOException | RuntimeException failure) {
            // Path and JDBC exceptions can include private settings.
            throw new IllegalStateException("Cannot start Pulse host");
        }
    }

    private static Supervised start(String project, ProjectStore store, Path runtime, InstantSource clock,
                                    Instant now) throws IOException {
        try {
            var host = new Supervised(project, store, runtime, clock, now);
            return host.activate();
        } catch (IOException | RuntimeException failure) {
            store.close();
            throw failure;
        }
    }

    private synchronized Supervised activate() {
        try {
            timer.scheduleWithFixedDelay(this::rotate, 60, 60, TimeUnit.SECONDS);
            rotate();
            return this;
        } catch (RuntimeException failure) {
            close();
            throw failure;
        }
    }

    private Instant now() {
        var instant = clock.instant();
        if (instant.isAfter(observed)) {
            observed = instant;
        }
        return observed;
    }

    synchronized void rotate() {
        if (timer.isShutdown()) {
            return;
        }
        try {
            byte[] secret = new byte[32];
            random.nextBytes(secret);
            var token = Base64.getUrlEncoder().withoutPadding().encode(secret);
            expiry = now().plusSeconds(120);
            handoff.publish(token);
            current = token;
        } catch (IOException | RuntimeException failure) {
            close();
            throw new IllegalStateException("Cannot refresh Pulse grant");
        }
    }

    synchronized Snapshot read(String token) {
        Instant at = now();
        if (current == null || !at.isBefore(expiry) || token == null || token.length() != current.length
                || !MessageDigest.isEqual(current, token.getBytes(StandardCharsets.UTF_8))) {
            throw new SecurityException("Access denied");
        }
        return store.reconcile(project, at);
    }

    @Override
    public synchronized void close() {
        if (!timer.isShutdown()) {
            current = null;
            timer.shutdownNow();
            store.close();
            handoff.close();
        }
    }
}
