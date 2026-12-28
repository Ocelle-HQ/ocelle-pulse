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

/** Inspect the borrowed standard handle without reading a frame or closing the handle. */
final class WindowsInput {
    private static final int STD_INPUT_HANDLE = -10;
    private static final int PIPE_SERVER_END = 1;

    private WindowsInput() {}

    static boolean isPipe() throws IOException {
        try (var arena = Arena.ofConfined()) {
            return inspect(SymbolLookup.libraryLookup("kernel32", arena), arena);
        }
    }

    static boolean inspect(SymbolLookup kernel, Arena arena) throws IOException {
        var linker = Linker.nativeLinker();
        var standard = linker.downcallHandle(kernel.findOrThrow("GetStdHandle"),
                FunctionDescriptor.of(ADDRESS, JAVA_INT));
        var info = linker.downcallHandle(kernel.findOrThrow("GetNamedPipeInfo"),
                FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS));
        var peek = linker.downcallHandle(kernel.findOrThrow("PeekNamedPipe"),
                FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, ADDRESS, ADDRESS, ADDRESS));
        var flags = arena.allocate(JAVA_INT);
        var instances = arena.allocate(JAVA_INT);
        var unused = MemorySegment.NULL;
        try {
            var input = (MemorySegment) standard.invokeExact(STD_INPUT_HANDLE);
            // CreatePipe returns a single-instance byte pipe with its read handle on the server end.
            int ok = (int) info.invokeExact(input, flags, unused, unused, instances);
            return ok != 0 && flags.get(JAVA_INT, 0) == PIPE_SERVER_END && instances.get(JAVA_INT, 0) == 1
                    && (int) peek.invokeExact(input, unused, 0, unused, unused, unused) != 0;
        } catch (Error error) {
            throw error;
        } catch (Throwable failure) {
            throw new IOException("Cannot inspect supervisor input", failure);
        }
    }
}
