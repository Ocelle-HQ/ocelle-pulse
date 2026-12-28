// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.runtime;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;

/** The native supervisor owns the private parent and its ancestors. */
final class Handoff implements AutoCloseable {
    private static final String PRIVATE = "rwx------";
    private final Path directory;
    private final Path grant;
    private final BasicFileAttributes launch;
    private BasicFileAttributes published;

    Handoff(Path directory) throws IOException {
        var parent = directory.getParent();
        if (parent == null || !parent.equals(parent.toRealPath())) {
            throw new IOException("Noncanonical runtime directory");
        }
        checkMode(parent);
        this.directory = Files.createDirectory(directory,
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString(PRIVATE)));
        launch = attributes(directory);
        grant = directory.resolve("read.token");
    }

    private static void checkMode(Path path) throws IOException {
        if (!Files.getPosixFilePermissions(path).equals(PosixFilePermissions.fromString(PRIVATE))) {
            throw new IOException("Expected private directory");
        }
    }

    private static BasicFileAttributes attributes(Path path) throws IOException {
        return Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
    }

    private static boolean owns(Path path, BasicFileAttributes entry) throws IOException {
        var current = attributes(path);
        return entry.fileKey().equals(current.fileKey()) && entry.creationTime().equals(current.creationTime());
    }

    void publish(byte[] token) throws IOException {
        if (!owns(directory, launch) || (published != null && !owns(grant, published))) {
            throw new IOException("Replaced handoff");
        }
        checkMode(directory.getParent());
        checkMode(directory);
        var next = Files.createTempFile(directory, "next", ".tmp",
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        try {
            Files.write(next, token);
            var identity = attributes(next);
            Files.move(next, grant, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            published = identity;
        } finally {
            Files.deleteIfExists(next);
        }
    }

    @Override
    public void close() {
        try {
            if (owns(directory, launch)) {
                if (published != null && owns(grant, published)) {
                    Files.delete(grant);
                }
                Files.delete(directory);
            }
        } catch (IOException failure) {
            System.getLogger(Handoff.class.getName()).log(System.Logger.Level.WARNING,
                    "Could not remove a Pulse runtime entry.");
        }
    }
}
