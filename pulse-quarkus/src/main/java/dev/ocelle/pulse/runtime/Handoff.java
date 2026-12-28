// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.runtime;

import dev.ocelle.pulse.files.WindowsFiles;
import java.io.File;
import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermissions;

/** The native supervisor owns the private parent and its ancestors. */
final class Handoff implements AutoCloseable {
    private static final boolean WINDOWS = File.separator.equals("\\");
    private static final int RETRIES = WINDOWS ? 40 : 0;
    private static final String PRIVATE = "rwx------";
    @FunctionalInterface
    interface Rename {
        void move(Path source, Path target) throws IOException;
    }

    private final Rename atomic;
    private final Rename extended;
    private final Path directory;
    private final Path grant;
    private final Path marker;
    private final Object launch;
    private Object published;
    private Object armed;

    Handoff(Path directory) throws IOException {
        this(directory, (source, target) -> Files.move(source, target, StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING), WINDOWS ? WindowsRename::replace : null);
    }

    Handoff(Path directory, Rename atomic, Rename extended) throws IOException {
        this.atomic = atomic;
        this.extended = extended;
        var parent = directory.getParent();
        if (parent == null || !parent.equals(parent.toRealPath()) || !directory.equals(directory.normalize())) {
            throw new IOException("Noncanonical runtime directory");
        }
        directoryId(parent);
        this.directory = Files.createDirectory(directory, attributes(PRIVATE));
        launch = directoryId(directory);
        grant = directory.resolve("read.token");
        marker = directory.resolve("keep.running");
    }

    private static FileAttribute<?>[] attributes(String mode) {
        // Windows inherits the validated parent ACL. Check the inherited result before writing.
        return WINDOWS ? new FileAttribute<?>[0] : new FileAttribute<?>[] {
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString(mode))};
    }

    private static Object directoryId(Path path) throws IOException {
        if (WINDOWS) {
            return WindowsFiles.directoryId(path);
        }
        if (!Files.getPosixFilePermissions(path).equals(PosixFilePermissions.fromString(PRIVATE))) {
            throw new IOException("Expected private directory");
        }
        return posixId(path);
    }

    private record PosixId(Object key, FileTime created) {}

    private static Object fileId(Path path) throws IOException {
        return WINDOWS ? WindowsFiles.fileId(path) : posixId(path);
    }

    private static PosixId posixId(Path path) throws IOException {
        var attrs = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (attrs.fileKey() == null) {
            throw new IOException("Missing file identity");
        }
        return new PosixId(attrs.fileKey(), attrs.creationTime());
    }

    void armStop() throws IOException {
        checkLaunch();
        armed = fileId(Files.createFile(marker, attributes("rw-------")));
    }

    boolean stopRequested() {
        return Files.notExists(marker, LinkOption.NOFOLLOW_LINKS);
    }

    private void checkLaunch() throws IOException {
        directoryId(directory.getParent());
        if (!launch.equals(directoryId(directory))) {
            throw new IOException("Replaced runtime directory");
        }
    }

    void publish(byte[] token) throws IOException {
        checkLaunch();
        var next = Files.createTempFile(directory, "next", ".tmp", attributes("rw-------"));
        var id = fileId(next);
        try {
            Files.write(next, token, LinkOption.NOFOLLOW_LINKS);
            retry(() -> replace(next, id), RETRIES);
            published = movedIdentity(id, fileId(grant));
        } catch (IOException | RuntimeException failure) {
            checkLaunch();
            // The move may have completed before an error closing the native handle.
            removeOwned(grant, id);
            removeOwned(next, id);
            throw failure;
        }
    }

    static Object movedIdentity(Object before, Object after) throws IOException {
        if (before.equals(after)) {
            return after;
        }
        // NTFS tunneling can copy the previous destination's creation timestamp onto
        // a renamed file. Only accept that change for the same volume and file index.
        if (before instanceof String from && after instanceof String to) {
            int boundary = from.lastIndexOf('/');
            if (boundary > 0 && boundary == to.lastIndexOf('/') && from.regionMatches(0, to, 0, boundary)) {
                return after;
            }
        }
        throw new IOException("Unexpected file after move");
    }

    private void verifyPair(Path next, Object id) throws IOException {
        checkLaunch();
        if (!id.equals(fileId(next)) || (published != null && !published.equals(fileId(grant)))) {
            throw new IOException("Replaced handoff");
        }
    }

    private void replace(Path next, Object id) throws IOException {
        verifyPair(next, id);
        try {
            atomic.move(next, grant);
        } catch (FileSystemException blocked) {
            if (extended == null || published == null) {
                throw blocked;
            }
            // MoveFileEx can refuse an open target even with delete sharing.
            verifyPair(next, id);
            extended.move(next, grant);
        }
    }

    @FunctionalInterface
    interface Move {
        void run() throws IOException;
    }

    // A Windows reader can temporarily deny replacement. Never rewrite a live grant.
    static void retry(Move move, int retries) throws IOException {
        for (int attempt = 0; ; attempt++) {
            try {
                move.run();
                return;
            } catch (FileSystemException busy) {
                if (attempt >= retries) {
                    throw busy;
                }
                try {
                    Thread.sleep(50);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted grant rotation", interrupted);
                }
            }
        }
    }

    private static void removeOwned(Path path, Object expected) throws IOException {
        if (expected != null && !Files.notExists(path, LinkOption.NOFOLLOW_LINKS)
                && expected.equals(fileId(path))) {
            Files.delete(path);
        }
    }

    @Override
    public void close() {
        try {
            retry(() -> {
                checkLaunch();
                removeOwned(grant, published);
                removeOwned(marker, armed);
                Files.delete(directory);
            }, RETRIES);
        } catch (IOException failure) {
            System.getLogger(Handoff.class.getName()).log(System.Logger.Level.WARNING,
                    "Could not remove a Pulse runtime entry.");
        }
    }
}
