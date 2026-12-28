// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.files;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandles;
import java.util.HexFormat;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Exercise the Java 25 call boundary with synthetic Win32 responses on the Linux runner. */
class WindowsHandleTest {
    private int closed;
    private long result = 42;
    private int infoStatus = 1;
    private int driveType = 3;
    private int closeStatus = 1;
    private int tokenStatus = 1;
    private int securityStatus = 1;

    private int drive(MemorySegment root) {
        return driveType;
    }

    private MemorySegment open(MemorySegment name, int access, int share, MemorySegment security, int mode,
                               int flags, MemorySegment template) {
        return MemorySegment.ofAddress(access == 0x20080 && share == 7 && mode == 3 && flags == 0x2200000
                ? result : -1);
    }

    private int close(MemorySegment handle) {
        closed++;
        return closeStatus;
    }

    private int info(MemorySegment handle, MemorySegment bytes) {
        bytes.set(JAVA_INT, 0, 0x10);
        bytes.set(JAVA_INT, 44, 27);
        return infoStatus;
    }

    private int token(MemorySegment handle, int type, MemorySegment bytes, int size, MemorySegment length) {
        bytes.set(ADDRESS, 0, bytes.asSlice(16));
        bytes.asSlice(16).copyFrom(MemorySegment.ofArray(HexFormat.of().parseHex(WindowsSecurityTest.USER)));
        return type == 1 && handle.address() == -4 ? tokenStatus : 0;
    }

    private int security(MemorySegment handle, int requested, MemorySegment bytes, int size, MemorySegment length) {
        var acl = WindowsSecurityTest.descriptor(3);
        bytes.copyFrom(MemorySegment.ofBuffer(acl));
        length.set(JAVA_INT, 0, acl.capacity());
        return requested == 5 && handle.address() == 42 ? securityStatus : 0;
    }

    private MemorySegment stub(Arena arena, String name, MemoryLayout resultType, MemoryLayout... arguments) {
        var descriptor = FunctionDescriptor.of(resultType, arguments);
        try {
            var method = MethodHandles.lookup().findVirtual(getClass(), name, descriptor.toMethodType());
            return Linker.nativeLinker().upcallStub(method.bindTo(this), descriptor, arena);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private static MemoryLayout buffer(int size) {
        return ADDRESS.withTargetLayout(MemoryLayout.sequenceLayout(size, java.lang.foreign.ValueLayout.JAVA_BYTE));
    }

    private SymbolLookup symbols(Arena arena) {
        return name -> Optional.of(switch (name) {
            case "GetDriveTypeW" -> stub(arena, "drive", JAVA_INT, ADDRESS);
            case "CreateFileW" -> stub(arena, "open", ADDRESS, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS);
            case "CloseHandle" -> stub(arena, "close", JAVA_INT, ADDRESS);
            case "GetFileInformationByHandle" -> stub(arena, "info", JAVA_INT, ADDRESS, buffer(52));
            case "GetTokenInformation" -> stub(arena, "token", JAVA_INT, ADDRESS, JAVA_INT, buffer(256), JAVA_INT, buffer(4));
            case "GetKernelObjectSecurity" -> stub(arena, "security", JAVA_INT, ADDRESS, JAVA_INT, buffer(65536), JAVA_INT, buffer(4));
            default -> throw new AssertionError(name);
        });
    }

    @Test
    void rejectsRemoteStorageAndFailedAccessChecks() {
        try (var arena = Arena.ofConfined()) {
            var api = new WindowsHandle(arena, symbols(arena), symbols(arena));
            String path = "C:\\private data";
            driveType = 4;
            assertThrows(IOException.class, () -> api.read(path, true));
            assertEquals(0, closed);
            driveType = 3;
            tokenStatus = 0;
            assertThrows(IOException.class, () -> api.read(path, true));
            tokenStatus = 1;
            securityStatus = 0;
            assertThrows(IOException.class, () -> api.read(path, true));
            securityStatus = 1;
            closeStatus = 0;
            assertThrows(IOException.class, () -> api.read(path, true));
            assertEquals(3, closed);
        }
    }

    @Test
    void releasesEveryOpenedHandleEvenOnFailure() throws Throwable {
        try (var arena = Arena.ofConfined()) {
            var api = new WindowsHandle(arena, symbols(arena), symbols(arena));
            String path = "C:\\private data";
            assertEquals("0/27/0", api.read(path, true));
            infoStatus = 0;
            assertThrows(IOException.class, () -> api.read(path, true));
            result = -1;
            assertThrows(IOException.class, () -> api.read(path, true));
            result = 0;
            assertThrows(IOException.class, () -> api.read(path, true));
            assertEquals(2, closed);
        }
    }
}
