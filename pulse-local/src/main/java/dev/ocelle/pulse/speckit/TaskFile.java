// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.speckit;

import dev.ocelle.pulse.speckit.SpecKitLinks.Checkbox;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;

/** A deliberately narrow subset of Spec Kit tasks.md. Uncertain input cannot confirm ownership. */
final class TaskFile {
    private static final int MAX_BYTES = 131072;
    private static final Pattern ROW = Pattern.compile("- \\[([ xX])\\] (T[0-9]{3}) \\S.*");

    private TaskFile() {}

    static Map<String, Checkbox> read(byte[] bytes) throws IOException {
        if (bytes.length > MAX_BYTES) {
            return Map.of();
        }
        var text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        Map<String, Checkbox> tasks = new HashMap<>();
        for (String line : text.lines().toList()) {
            var trimmed = line.stripLeading();
            if (trimmed.startsWith("```") || trimmed.startsWith("~~~") || line.contains("<!--")) {
                return Map.of();
            }
            if (!trimmed.startsWith("-") || !trimmed.substring(1).stripLeading().startsWith("[")) {
                continue;
            }
            var row = ROW.matcher(line);
            if (!row.matches()) {
                return Map.of();
            }
            var state = " ".equals(row.group(1)) ? Checkbox.OPEN : Checkbox.CHECKED;
            tasks.merge(row.group(2), state, (left, right) -> Checkbox.UNKNOWN);
        }
        return Map.copyOf(tasks);
    }
}
