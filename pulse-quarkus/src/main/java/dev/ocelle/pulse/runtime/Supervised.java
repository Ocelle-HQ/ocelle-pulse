// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.runtime;

import dev.ocelle.pulse.application.Presence;
import dev.ocelle.pulse.application.Snapshot;
import dev.ocelle.pulse.claude.ClaudeHooks;
import dev.ocelle.pulse.codex.CodexHooks;
import dev.ocelle.pulse.gemini.GeminiHooks;
import dev.ocelle.pulse.ingest.HookBridge;
import dev.ocelle.pulse.ingest.LocalObservations.Result;
import dev.ocelle.pulse.ingest.LocalObservations.Scope;
import dev.ocelle.pulse.ingest.LocalObservations;
import dev.ocelle.pulse.kitty.KittyClaims;
import dev.ocelle.pulse.runtime.SupervisedProducers.Fact;
import dev.ocelle.pulse.runtime.SupervisedProducers.Launch;
import dev.ocelle.pulse.runtime.SupervisedProducers.Provider;
import dev.ocelle.pulse.speckit.SpecKitLinks;
import dev.ocelle.pulse.sqlite.ProjectStore;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.IntConsumer;

/** Serialize grant changes and authenticated reads over one store. */
final class Supervised implements AutoCloseable {
    private static final String PROJECT_SETTING = "PULSE_PROJECT";
    private static final String STORE_SETTING = "PULSE_STORE";
    private static final String RUN_SETTING = "PULSE_RUN_DIR";
    private static final String DATA_SETTING = "PULSE_DATA_DIR";
    private static final Set<String> SETTINGS = Set.of(
            PROJECT_SETTING, STORE_SETTING, RUN_SETTING, DATA_SETTING, CodexPipe.SETTING);
    private final String project;
    private final ProjectStore store;
    private final Handoff handoff;
    private final InstantSource clock;
    private final SecureRandom random = new SecureRandom();
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
    private Instant observed;
    private Instant expiry;
    private byte[] current;
    private long pipeSequence;
    private boolean pipeBound;
    private IntConsumer desktopExit;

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

    private record Settings(String project, String mode, Path runtime, Path data, Scope pipe) {}

    private static Settings settings(Map<String, String> env) throws IOException {
        String project = required(env, PROJECT_SETTING);
        String mode = required(env, STORE_SETTING);
        Path runtime = Path.of(required(env, RUN_SETTING));
        Path data = env.containsKey(DATA_SETTING) ? Path.of(required(env, DATA_SETTING)) : null;
        if (!project.matches("[a-zA-Z0-9_-]{1,128}") || !runtime.isAbsolute()) {
            throw new IllegalArgumentException("Invalid host setting");
        }
        if ("sqlite".equals(mode)) {
            if (data == null || !data.isAbsolute()) {
                throw new IllegalArgumentException("Expected data directory");
            }
        } else if (!"memory".equals(mode) || data != null) {
            throw new IllegalArgumentException("Invalid store settings");
        }
        var pipe = env.containsKey(CodexPipe.SETTING)
                ? CodexPipe.inherited(project, env.get(CodexPipe.SETTING)) : null;
        return new Settings(project, mode, runtime, data, pipe);
    }

    static Supervised open(Map<String, String> env, InstantSource clock) {
        Settings launch;
        try {
            launch = settings(env);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalStateException("Cannot start Pulse host [invalid-configuration]");
        } catch (IOException | RuntimeException failure) {
            throw unavailable(failure);
        }

        try {
            var now = clock.instant();
            var store = ProjectStore.open(launch.project(), launch.mode(), launch.data(), Duration.ofMinutes(1), now);
            return start(launch.project(), store, launch.runtime(), clock, now, launch.pipe());
        } catch (IOException | RuntimeException failure) {
            throw unavailable(failure);
        }
    }

    static IllegalStateException unavailable(Exception failure) {
        // Never forward private path, provider or JDBC details to the supervisor.
        if (failure instanceof UnsupportedOperationException || failure instanceof AtomicMoveNotSupportedException
                || failure instanceof ProjectStore.UnsupportedStorage) {
            return new IllegalStateException("Cannot start Pulse host [unsupported-capability]");
        }
        return new IllegalStateException("Cannot start Pulse host");
    }

    private static Supervised start(String project, ProjectStore store, Path runtime, InstantSource clock,
                                    Instant now, Scope pipe) throws IOException {
        try {
            var host = new Supervised(project, store, runtime, clock, now);
            return host.activate(pipe);
        } catch (IOException | RuntimeException failure) {
            store.close();
            throw failure;
        }
    }

    private synchronized Supervised activate(Scope pipe) throws IOException {
        try {
            timer.scheduleWithFixedDelay(this::rotate, 60, 60, TimeUnit.SECONDS);
            publishGrant();
            if (pipe != null) {
                Thread.ofPlatform().daemon().name("pulse-stdin").start(bindPipe(pipe, System.in));
            }
            return this;
        } catch (IOException | RuntimeException failure) {
            close();
            throw failure;
        }
    }

    synchronized void watchForStop(IntConsumer exit) {
        try {
            handoff.armStop();
            desktopExit = exit;
            timer.scheduleWithFixedDelay(this::checkStop, 1, 1, TimeUnit.SECONDS);
        } catch (IOException | RuntimeException failure) {
            close();
            throw unavailable(failure);
        }
    }

    synchronized void checkStop() {
        if (!timer.isShutdown() && handoff.stopRequested()) {
            stopDesktop(0);
        }
    }

    private void stopDesktop(int status) {
        int result = 1;
        try {
            close();
            result = status;
        } finally {
            if (desktopExit != null) {
                desktopExit.accept(result);
            }
        }
    }

    synchronized Runnable bindPipe(Scope scope, InputStream input) {
        if (pipeBound) {
            throw new IllegalStateException("Producer already bound");
        }
        var deadline = expiry;
        var launch = connect(Provider.CODEX, scope, deadline);
        pipeBound = true;
        return () -> {
            try (launch) {
                CodexPipe.consume(input, frame -> admit(launch, deadline, frame));
            }
        };
    }

    // Serialize the position and submission with all other host operations, including rotation.
    private synchronized boolean admit(Launch launch, Instant deadline, String frame) {
        var at = now();
        if (current == null || !at.isBefore(deadline)) {
            return false;
        }
        var position = store.reconcile(project, at).position();
        var id = UUID.randomUUID().toString().replace("-", "");
        var stamp = new HookBridge.Stamp(launch.incarnation(), id, ++pipeSequence, at.toEpochMilli());
        return launch.submit(position, stamp, frame) == Result.COMMITTED;
    }

    private Instant now() {
        var instant = clock.instant();
        if (instant.isAfter(observed)) {
            observed = instant;
        }
        return observed;
    }

    private void publishGrant() throws IOException {
        byte[] secret = new byte[32];
        random.nextBytes(secret);
        var token = Base64.getUrlEncoder().withoutPadding().encode(secret);
        expiry = now().plusSeconds(120);
        handoff.publish(token);
        current = token;
    }

    synchronized void rotate() {
        if (timer.isShutdown()) {
            return;
        }
        try {
            publishGrant();
        } catch (IOException | RuntimeException failure) {
            // The scheduler captures thrown exceptions. Report only the safe failure category.
            System.getLogger(Supervised.class.getName()).log(System.Logger.Level.ERROR,
                    "Cannot refresh Pulse grant [rotation-failed]");
            stopDesktop(1);
            throw new IllegalStateException("Cannot refresh Pulse grant");
        }
    }

    /** Only the trusted supervisor creates a binding. The producer receives this handle alone. */
    synchronized Launch connect(Provider provider, Scope scope, Instant expires) {
        Instant at = now();
        if (current == null || !project.equals(scope.project()) || !at.isBefore(expires)
                || expires.isAfter(at.plusSeconds(120))) {
            throw new SecurityException("Producer access denied");
        }
        InstantSource hostClock = this::now;
        var binding = LocalObservations.open(new Presence(store), hostClock.withZone(ZoneOffset.UTC), scope, expires);
        return new Producer(provider, new HookBridge(binding, scope));
    }

    private final class Producer implements Launch {
        private final String incarnation = UUID.randomUUID().toString().replace("-", "");
        private final Provider provider;
        private HookBridge bridge;

        private Producer(Provider provider, HookBridge bridge) {
            this.provider = Objects.requireNonNull(provider);
            this.bridge = bridge;
        }

        @Override
        public String incarnation() {
            return incarnation;
        }

        private boolean admitted(HookBridge.Stamp stamp) {
            return current != null && bridge != null && stamp != null && incarnation.equals(stamp.incarnation());
        }

        @Override
        public Result submit(Snapshot.Position expected, HookBridge.Stamp stamp, String frame) {
            synchronized (Supervised.this) {
                if (!admitted(stamp)) {
                    return Result.UNAUTHORIZED;
                }
                return switch (provider) {
                    case CLAUDE -> new ClaudeHooks(bridge).submit(expected, stamp, frame);
                    case CODEX -> new CodexHooks(bridge).submit(expected, stamp, frame);
                    case GEMINI -> new GeminiHooks(bridge).submit(expected, stamp, frame);
                };
            }
        }

        @Override
        public Result observe(Snapshot.Position expected, HookBridge.Stamp stamp, String sessionId, Fact fact) {
            synchronized (Supervised.this) {
                if (!admitted(stamp)) {
                    return Result.UNAUTHORIZED;
                }
                return bridge.submit(expected, stamp, sessionId, fact.signal);
            }
        }

        @Override
        public void close() {
            synchronized (Supervised.this) {
                bridge = null;
            }
        }
    }

    synchronized KittyClaims.Link claim(String token, KittyClaims.Work work, KittyClaims.Report report) {
        authorize(token);
        var binding = KittyClaims.open(project, expiry, this::now, new Presence(store), ignored -> report);
        return binding.endpoint().query(binding.permit(), work);
    }

    synchronized SpecKitLinks.Link task(String token, SpecKitLinks.Task task, SpecKitLinks.Input input) {
        authorize(token);
        var binding = SpecKitLinks.open(project, expiry, this::now, new Presence(store), ignored -> input);
        return binding.query().resolve(binding.permit(), task);
    }

    synchronized Snapshot read(String token) {
        return store.reconcile(project, authorize(token));
    }

    synchronized Instant authorize(String token) {
        Instant at = now();
        if (current == null || !at.isBefore(expiry) || token == null || token.length() != current.length
                || !MessageDigest.isEqual(current, token.getBytes(StandardCharsets.UTF_8))) {
            throw new SecurityException("Access denied");
        }
        return at;
    }

    @Override
    public synchronized void close() {
        if (!timer.isShutdown()) {
            current = null;
            timer.shutdown();
            try {
                store.close();
            } finally {
                handoff.close();
            }
        }
    }
}
