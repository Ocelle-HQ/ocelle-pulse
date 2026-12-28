// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.runtime;

import dev.ocelle.pulse.ingest.LocalObservations.Scope;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/** Only the trusted supervisor may own the write end of this inherited pipe. */
final class CodexPipe {
    static final String SETTING = "PULSE_STDIN_SOURCE";
    private static final String CODEX = "636f6465780000000000000000000000";
    private static final Pattern FRAME = Pattern.compile("(SessionStart|UserPromptSubmit|Stop)\\t[0-9a-f]{32}");

    private CodexPipe() {}

    static Scope inherited(String project, String source) throws IOException {
        var scope = new Scope(project, CODEX, source);
        if (!isPipe(java.io.File.separatorChar)) {
            throw new IOException("Expected an inherited pipe");
        }
        return scope;
    }

    static boolean isPipe(char separator) throws IOException {
        return separator == '\\'
                ? WindowsInput.isPipe()
                : Files.readSymbolicLink(Path.of("/proc/self/fd/0")).toString().startsWith("pipe:[");
    }

    /** Fail closed on EOF, malformed framing, expired authority or failed admission. */
    static void consume(InputStream input, Predicate<String> submit) {
        try {
            String frame;
            do {
                frame = next(input);
            } while (FRAME.matcher(frame).matches() && submit.test(frame));
        } catch (IOException | RuntimeException unavailable) {
            // Neither input nor store errors belong in process output.
        }
    }

    private static String next(InputStream input) throws IOException {
        byte[] bytes = new byte[49]; // UserPromptSubmit, tab and the 32-byte session handle
        for (int i = 0; i <= bytes.length; i++) {
            int value = input.read();
            if (value == '\n') {
                return new String(bytes, 0, i, StandardCharsets.US_ASCII);
            }
            if (value < 0 || i == bytes.length) {
                break;
            }
            bytes[i] = (byte) value;
        }
        return "";
    }
}
