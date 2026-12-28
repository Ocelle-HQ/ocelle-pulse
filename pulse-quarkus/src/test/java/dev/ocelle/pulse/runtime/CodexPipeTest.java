// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.runtime;

import static org.junit.jupiter.api.Assertions.*;

import dev.ocelle.pulse.domain.Session;
import dev.ocelle.pulse.ingest.LocalObservations.Scope;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

class CodexPipeTest {
    private static final String PROJECT = "a".repeat(32);
    private static final String SOURCE = "b".repeat(32);
    private static final String SESSION = "d".repeat(32);
    private static final String START = "SessionStart\t" + SESSION + "\n";
    private static final String BUSY = "UserPromptSubmit\t" + SESSION + "\n";
    private static final String IDLE = "Stop\t" + SESSION + "\n";
    @TempDir Path home;
    private Instant now = Instant.EPOCH;

    @Test
    void sourceAloneCannotSilentlyEnableAnUnsupervisedPipe() {
        var bootstrap = new Bootstrap(Bootstrap.queries());
        var settings = Map.of("PULSE_STDIN_SOURCE", "private-input-marker");
        var failure = assertThrows(IllegalStateException.class, () -> bootstrap.start(settings, () -> now));
        assertEquals("Cannot start Pulse host [invalid-configuration]", failure.getMessage());
        assertNull(failure.getCause());
    }

    private static ByteArrayInputStream pipe(String data) {
        return new ByteArrayInputStream(data.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void malformedOrUnterminatedInputCannotReachAdmissionOrResynchronize() {
        for (String invalid : List.of("private-input-marker\n", "Stop\t" + SESSION + "\r\n",
                "Stop\t" + "A".repeat(32) + "\n", "x".repeat(5000) + "\n", "Stop\t" + SESSION)) {
            var received = new ArrayList<String>();
            var input = pipe(invalid.endsWith("\n") ? invalid + START : invalid);
            CodexPipe.consume(input, received::add);
            assertTrue(received.isEmpty());
        }
    }

    @Test
    void failedAdmissionStopsWithoutForwardingPrivateDiagnostics() {
        var input = pipe(START + BUSY);
        CodexPipe.consume(input, frame -> {
            throw new IllegalStateException("private-store-marker");
        });
        assertEquals(BUSY.length(), input.available());
        CodexPipe.consume(input, frame -> false);
        assertEquals(0, input.available());
    }

    private Map<String, String> settings() {
        return Map.of("PULSE_PROJECT", PROJECT, "PULSE_STORE", "memory",
                "PULSE_RUN_DIR", home.resolve("run").toString());
    }

    private String grant() throws IOException {
        return Files.readString(home.resolve("run/read.token"));
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void validConfigurationStillRequiresAnAnonymousPipe() throws IOException {
        var stdin = Path.of("/proc/self/fd/0");
        if (Files.isSymbolicLink(stdin) && Files.readSymbolicLink(stdin).toString().startsWith("pipe:[")) {
            var scope = CodexPipe.inherited(PROJECT, SOURCE);
            assertEquals(PROJECT, scope.project());
            assertEquals(SOURCE, scope.source());
            assertEquals("636f6465780000000000000000000000", scope.provider());
        } else {
            assertThrows(IOException.class, () -> CodexPipe.inherited(PROJECT, SOURCE));
        }
    }

    @Test
    void malformedSourceFailsBeforeHandoffWithoutEchoingTheValue() {
        var env = new HashMap<>(settings());
        env.put(CodexPipe.SETTING, "private-source-marker");
        var failure = assertThrows(IllegalStateException.class, () -> Supervised.open(env, () -> now));
        assertEquals("Cannot start Pulse host [invalid-configuration]", failure.getMessage());
        assertNull(failure.getCause());
        assertFalse(Files.exists(home.resolve("run")));
    }

    @Test
    void tiedFramesKeepTheirOrderAndNeverImplyAvailability() throws IOException {
        var scope = new Scope(PROJECT, "636f6465780000000000000000000000", SOURCE);
        try (var host = Supervised.open(settings(), () -> now)) {
            host.bindPipe(scope, pipe(START + BUSY + IDLE)).run();
            var view = host.read(grant());
            assertEquals(1, view.sessions().size());
            var entry = view.sessions().entrySet().iterator().next();
            assertEquals(scope.provider(), entry.getKey().provider());
            assertEquals(SESSION, entry.getKey().sessionId());
            assertEquals(Session.Liveness.LIVE, entry.getValue().liveness());
            assertEquals(Session.Activity.IDLE, entry.getValue().activity());
            assertEquals(0, view.availableCount());
        }
    }

    @Test
    void shutdownRevokesAQueuedReaderBeforeItCanDrainThePipe() {
        var scope = new Scope(PROJECT, "636f6465780000000000000000000000", SOURCE);
        var input = pipe(START + BUSY);
        Runnable pending;
        try (var host = Supervised.open(settings(), () -> now)) {
            pending = host.bindPipe(scope, input);
        }
        pending.run();
        assertEquals(BUSY.length(), input.available());
        assertFalse(Files.exists(home.resolve("run")));
    }

    @Test
    void readRotationCannotRenewProducer() throws IOException {
        var scope = new Scope(PROJECT, "636f6465780000000000000000000000", SOURCE);
        try (var host = Supervised.open(settings(), () -> now)) {
            var pending = host.bindPipe(scope, pipe(START));
            now = now.plusSeconds(60);
            host.rotate();
            now = now.plusSeconds(60);
            pending.run();
            assertTrue(host.read(grant()).sessions().isEmpty());
            var replacement = pipe(START);
            assertThrows(IllegalStateException.class, () -> host.bindPipe(scope, replacement));
        }
    }
}
