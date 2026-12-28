// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.runtime;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.Path;

/** Replace a private NTFS entry while existing readers retain their original file. */
final class WindowsRename {
    private static final int DELETE = 0x10000;
    private static final int SHARE_ALL = 7;
    private static final int OPEN_EXISTING = 3;
    private static final int OPEN_REPARSE_POINT = 0x200000;
    private static final int FILE_RENAME_INFO_EX = 22;
    private static final int REPLACE_IF_EXISTS = 1;
    private static final int POSIX_SEMANTICS = 2;

    private WindowsRename() {}

    static void replace(Path source, Path target) throws IOException {
        try (var arena = Arena.ofConfined()) {
            rename(SymbolLookup.libraryLookup("kernel32", arena), arena, source.toString(), target.toString());
        }
    }

    // FILE_RENAME_INFO on Windows x64. RootDirectory is null for an absolute target.
    private static MemorySegment request(Arena arena, String target) {
        byte[] name = target.getBytes(StandardCharsets.UTF_16LE);
        var buffer = arena.allocate(24L + name.length, 8);
        buffer.set(JAVA_INT, 0, REPLACE_IF_EXISTS | POSIX_SEMANTICS);
        buffer.set(JAVA_INT, 16, name.length);
        buffer.asSlice(20).copyFrom(MemorySegment.ofArray(name));
        return buffer;
    }

    static void rename(SymbolLookup kernel, Arena arena, String source, String target) throws IOException {
        var linker = Linker.nativeLinker();
        var open = linker.downcallHandle(kernel.findOrThrow("CreateFileW"),
                FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS));
        var set = linker.downcallHandle(kernel.findOrThrow("SetFileInformationByHandle"),
                FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT));
        var close = linker.downcallHandle(kernel.findOrThrow("CloseHandle"),
                FunctionDescriptor.of(JAVA_INT, ADDRESS));
        var path = arena.allocateFrom(source, StandardCharsets.UTF_16LE);
        var buffer = request(arena, target);
        try {
            var handle = (MemorySegment) open.invokeExact(path, DELETE, SHARE_ALL, MemorySegment.NULL,
                    OPEN_EXISTING, OPEN_REPARSE_POINT, MemorySegment.NULL);
            if (handle.address() == -1 || handle.address() == 0) {
                throw new FileSystemException("Cannot open replacement grant");
            }
            int result;
            int closed;
            try {
                result = (int) set.invokeExact(handle, FILE_RENAME_INFO_EX, buffer, (int) buffer.byteSize());
            } finally {
                closed = (int) close.invokeExact(handle);
            }
            if (closed == 0) {
                throw new IOException("Cannot close replacement grant");
            }
            if (result == 0) {
                throw new FileSystemException("Cannot replace grant");
            }
        } catch (IOException | Error failure) {
            throw failure;
        } catch (Throwable failure) {
            throw new IOException("Cannot invoke grant replacement", failure);
        }
    }
}
