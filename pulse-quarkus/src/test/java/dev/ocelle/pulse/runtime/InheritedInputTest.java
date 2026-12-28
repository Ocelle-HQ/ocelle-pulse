// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.runtime;

import static org.junit.jupiter.api.Assertions.*;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

@EnabledOnOs({OS.LINUX, OS.WINDOWS})
class InheritedInputTest {
    private static final String FRAME = "SessionStart\t" + "d".repeat(32);

    @Test
    void acceptsOneFrameAndFinishesOnEof() throws Exception {
        check(ProcessBuilder.Redirect.PIPE, "accepted");
    }

    @Test
    void rejectsIdenticalBytesFromDisk(@TempDir Path home) throws Exception {
        var file = Files.writeString(home.resolve("session input"), FRAME + "\n");
        check(ProcessBuilder.Redirect.from(file.toFile()), "rejected");
    }

    private static void check(ProcessBuilder.Redirect stdin, String expected) throws Exception {
        var java = Path.of(System.getProperty("java.home"), "bin", "java");
        var app = Path.of(System.getProperty("pulse.test.jar")).getParent();
        var tests = Path.of(InheritedInputTest.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        var classpath = String.join(File.pathSeparator, tests.toString(),
                app.resolve("app") + File.separator + "*", app.resolve("lib/main") + File.separator + "*");
        var child = new ProcessBuilder(java.toString(), "--enable-native-access=ALL-UNNAMED",
                "-cp", classpath, InheritedInputTest.class.getName())
                .redirectInput(stdin).start();
        try {
            if (stdin == ProcessBuilder.Redirect.PIPE) {
                var ready = new FutureTask<>(child.inputReader()::readLine);
                Thread.startVirtualThread(ready);
                assertEquals("ready", ready.get(10, TimeUnit.SECONDS));
                try (var writer = child.getOutputStream()) {
                    writer.write((FRAME + "\n").getBytes(StandardCharsets.US_ASCII));
                }
            }
            assertTrue(child.waitFor(10, TimeUnit.SECONDS));
            assertEquals(0, child.exitValue(), () -> child.errorReader().lines().findFirst().orElse(""));
            assertEquals(expected, child.inputReader().readLine());
        } finally {
            child.destroyForcibly();
        }
    }

    public static void main(String[] args) {
        try {
            CodexPipe.inherited("a".repeat(32), "b".repeat(32));
            System.out.println("ready");
            System.out.flush();
            CodexPipe.consume(System.in, frame -> {
                if (FRAME.equals(frame)) {
                    System.out.println("accepted");
                }
                return true;
            });
        } catch (IOException rejected) {
            System.out.println("rejected");
        }
    }
}
