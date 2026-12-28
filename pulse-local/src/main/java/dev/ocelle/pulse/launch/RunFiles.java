// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.launch;

import dev.ocelle.pulse.http.SnapshotServer;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Set;

/** Own only the entries created during this launch, inside a trusted parent directory. */
final class RunFiles implements AutoCloseable {
    private record Entry(Path path, BasicFileAttributes created) {
        void remove() throws IOException {
            var current = attributes(path);
            if (!current.isSymbolicLink() && created.fileKey().equals(current.fileKey())
                    && created.creationTime().equals(current.creationTime())) {
                Files.delete(path);
            }
        }
    }

    private final Path directory;
    private final Deque<Entry> entries = new ArrayDeque<>();

    RunFiles(Path directory) throws IOException {
        this.directory = Files.createDirectory(directory,
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        remember(directory);
    }

    private static BasicFileAttributes attributes(Path path) throws IOException {
        return Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
    }

    void remember(Path path) throws IOException {
        entries.push(new Entry(path, attributes(path)));
    }

    void publish(SnapshotServer server) throws IOException {
        var path = directory.resolve("connection.properties");
        var mode = PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"));
        var options = Set.of(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        try (var file = Files.newByteChannel(path, options, mode)) {
            remember(path);
            var contents = StandardCharsets.US_ASCII.encode("uri=" + server.uri() + "\ntoken=" + server.token() + "\n");
            while (contents.hasRemaining()) {
                file.write(contents);
            }
        }
    }

    @Override
    public void close() {
        for (var entry : entries) {
            try {
                entry.remove();
            } catch (NoSuchFileException | DirectoryNotEmptyException preserved) {
                // Someone removed an entry or added unrelated content. Leave it alone.
            } catch (IOException failure) {
                System.getLogger(RunFiles.class.getName()).log(System.Logger.Level.WARNING,
                        "Could not remove a Pulse runtime entry.");
            }
        }
        entries.clear();
    }
}
