// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.runtime;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandles;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class WindowsRenameTest {
    private static final String TARGET = "C:\\private 猫\\read.token";
    private long opened = 42;
    private int calls;
    private int closes;
    private int renamed = 1;
    private int closed = 1;

    private MemorySegment open(MemorySegment path, int access, int share, MemorySegment security,
                               int creation, int flags, MemorySegment template) {
        return MemorySegment.ofAddress(access == 0x10000 && share == 7 && creation == 3 && flags == 0x200000
                ? opened : -1);
    }

    private int set(MemorySegment handle, int type, MemorySegment request, int bytes) {
        calls++;
        var expected = TARGET.getBytes(StandardCharsets.UTF_16LE);
        if (handle.address() != 42 || type != 22 || bytes < 20 + expected.length
                || request.get(JAVA_INT, 0) != 3 || request.get(ADDRESS, 8).address() != 0
                || request.get(JAVA_INT, 16) != expected.length) {
            return 0;
        }
        return request.asSlice(20, expected.length).mismatch(MemorySegment.ofArray(expected)) == -1 ? renamed : 0;
    }

    private int close(MemorySegment handle) {
        closes++;
        return closed;
    }

    private MemorySegment stub(Arena arena, String name, MemoryLayout result, MemoryLayout... params)
            throws ReflectiveOperationException {
        var signature = FunctionDescriptor.of(result, params);
        var target = MethodHandles.lookup().findVirtual(getClass(), name, signature.toMethodType());
        return Linker.nativeLinker().upcallStub(target.bindTo(this), signature, arena);
    }

    private void replace() throws Exception {
        try (var arena = Arena.ofConfined()) {
            var request = ADDRESS.withTargetLayout(MemoryLayout.sequenceLayout(24L + 2L * TARGET.length(), JAVA_BYTE));
            var api = Map.of(
                    "CreateFileW", stub(arena, "open", ADDRESS, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS),
                    "SetFileInformationByHandle", stub(arena, "set", JAVA_INT, ADDRESS, JAVA_INT, request, JAVA_INT),
                    "CloseHandle", stub(arena, "close", JAVA_INT, ADDRESS));
            WindowsRename.rename(name -> Optional.ofNullable(api.get(name)), arena, "C:\\private 猫\\next.tmp", TARGET);
        }
    }

    @Test
    void passesExtendedRenameFlagsAndUnicodeByteLengthThenCloses() throws Exception {
        replace();
        assertEquals(1, calls);
        assertEquals(1, closes);
    }

    @Test
    void releasesHandlesOnRenameFailureAndStopsOnCloseFailure() {
        renamed = 0;
        assertThrows(FileSystemException.class, this::replace);
        renamed = 1;
        closed = 0;
        assertThrowsExactly(IOException.class, this::replace);
        assertEquals(2, closes);
    }

    @Test
    void neverUsesOrClosesInvalidHandles() {
        opened = -1;
        assertThrows(FileSystemException.class, this::replace);
        opened = 0;
        assertThrows(FileSystemException.class, this::replace);
        assertEquals(0, calls);
        assertEquals(0, closes);
    }
}
