// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.files;

import static dev.ocelle.pulse.files.WindowsSecurity.require;
import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

final class WindowsHandle {
    private static final int READ_CONTROL_AND_ATTRIBUTES = 0x20080;
    private static final int BACKUP_SEMANTICS_NO_FOLLOW = 0x02200000;
    private static final int SHARE_ALL = 7;
    private static final int OPEN_EXISTING = 3;
    private static final int OWNER_AND_DACL = 5;
    private static final int DRIVE_FIXED = 3;
    private final Arena arena;
    private final SymbolLookup kernel;
    private final SymbolLookup security;

    WindowsHandle(Arena arena, SymbolLookup kernel, SymbolLookup security) {
        this.arena = arena;
        this.kernel = kernel;
        this.security = security;
    }

    static String inspect(String path, boolean directory) throws IOException {
        try (var arena = Arena.ofConfined()) {
            return new WindowsHandle(arena, SymbolLookup.libraryLookup("kernel32", arena),
                    SymbolLookup.libraryLookup("advapi32", arena)).read(path, directory);
        } catch (Error error) {
            throw error;
        } catch (Throwable failure) {
            throw new IOException("Cannot verify Windows entry", failure);
        }
    }

    private static MethodHandle bind(SymbolLookup lib, String name, MemoryLayout result, MemoryLayout... params) {
        return Linker.nativeLinker().downcallHandle(lib.findOrThrow(name), FunctionDescriptor.of(result, params));
    }

    String read(String path, boolean directory) throws Throwable {
        var drive = bind(kernel, "GetDriveTypeW", JAVA_INT, ADDRESS);
        require((int) drive.invokeExact(arena.allocateFrom(path.substring(0, 3), StandardCharsets.UTF_16LE)) == DRIVE_FIXED);
        var open = bind(kernel, "CreateFileW", ADDRESS, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS);
        var close = bind(kernel, "CloseHandle", JAVA_INT, ADDRESS);
        var name = arena.allocateFrom(path, StandardCharsets.UTF_16LE);
        var handle = (MemorySegment) open.invokeExact(name, READ_CONTROL_AND_ATTRIBUTES, SHARE_ALL,
                MemorySegment.NULL, OPEN_EXISTING, BACKUP_SEMANTICS_NO_FOLLOW, MemorySegment.NULL);
        require(handle.address() != -1 && handle.address() != 0);
        try {
            var info = bind(kernel, "GetFileInformationByHandle", JAVA_INT, ADDRESS, ADDRESS);
            var buffer = arena.allocate(52, 4);
            require((int) info.invokeExact(handle, buffer) != 0);
            verifyOwner(handle, directory);
            return identity(buffer.asByteBuffer().order(ByteOrder.LITTLE_ENDIAN), directory);
        } finally {
            require((int) close.invokeExact(handle) != 0);
        }
    }

    private void verifyOwner(MemorySegment handle, boolean directory) throws Throwable {
        var token = bind(security, "GetTokenInformation", JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT, ADDRESS);
        var user = arena.allocate(256, 8);
        var length = arena.allocate(JAVA_INT);
        // GetCurrentProcessToken() is a pseudo-handle. TokenUser returns a pointer into this buffer.
        require((int) token.invokeExact(MemorySegment.ofAddress(-4), 1, user, 256, length) != 0);
        int offset = Math.toIntExact(user.get(ADDRESS, 0).address() - user.address());
        String sid = WindowsSecurity.sid(user.asByteBuffer(), offset);
        var read = bind(security, "GetKernelObjectSecurity", JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT, ADDRESS);
        var descriptor = arena.allocate(65536, 4);
        require((int) read.invokeExact(handle, OWNER_AND_DACL, descriptor, 65536, length) != 0);
        WindowsSecurity.validate(descriptor.asSlice(0, length.get(JAVA_INT, 0)).asByteBuffer()
                .order(ByteOrder.LITTLE_ENDIAN), sid, directory);
    }

    // BY_HANDLE_FILE_INFORMATION contains DWORD-aligned fields, including its FILETIME values.
    static String identity(ByteBuffer info, boolean directory) throws IOException {
        require((info.getInt(0) & 0x410) == (directory ? 0x10 : 0));
        require(directory || info.getInt(40) == 1);
        require(info.getLong(44) != 0);
        return info.getInt(28) + "/" + info.getLong(44) + "/" + info.getLong(4);
    }
}
