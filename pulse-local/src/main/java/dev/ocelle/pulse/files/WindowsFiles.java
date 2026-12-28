// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.files;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Local NTFS entries under a trusted supervisor-owned parent. */
public final class WindowsFiles {
    private WindowsFiles() {}

    public static void requireDirectory(Path path) throws IOException {
        directoryId(path);
    }

    public static String directoryId(Path path) throws IOException {
        return inspect(path, true);
    }

    public static String fileId(Path path) throws IOException {
        return inspect(path, false);
    }

    private static String inspect(Path path, boolean directory) throws IOException {
        if (!path.isAbsolute() || path.toString().startsWith("\\\\") || !path.equals(path.toRealPath())
                || !"NTFS".equalsIgnoreCase(Files.getFileStore(path).type())) {
            throw new IOException("Expected a canonical NTFS entry");
        }
        return WindowsHandle.inspect(path.toString(), directory);
    }
}
