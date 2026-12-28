// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.files;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;

class WindowsSecurityTest {
    static final String USER = "0101000000000005e8030000";

    static ByteBuffer descriptor(int flags) {
        byte[] user = HexFormat.of().parseHex(USER);
        var bytes = ByteBuffer.allocate(96).order(ByteOrder.LITTLE_ENDIAN);
        bytes.putShort(2, (short) 0x8004).putInt(4, 20).putInt(16, 32).put(20, user);
        bytes.putShort(34, (short) 28).putShort(36, (short) 1);
        bytes.put(41, (byte) flags).putShort(42, (short) 20).putInt(44, 0x1f01ff).put(48, user);
        return bytes;
    }

    @Test
    void requiresFullInheritableUserAccessAndNoUntrustedTrustees() throws IOException {
        WindowsSecurity.validate(descriptor(0x13), USER, true);
        WindowsSecurity.validate(descriptor(0x10), USER, false);
        for (String sid : new String[]{"010100000000000512000000", "01020000000000052000000020020000"}) {
            byte[] trustee = HexFormat.of().parseHex(sid);
            var acl = descriptor(3).putShort(36, (short) 2).putShort(34, (short) (36 + trustee.length));
            acl.putShort(62, (short) (8 + trustee.length)).putInt(64, 0x1f01ff).put(68, trustee);
            WindowsSecurity.validate(acl, USER, true);
            acl.putInt(76, 9999);
            assertThrows(IOException.class, () -> WindowsSecurity.validate(acl, USER, true));
        }
    }

    @Test
    void refusesMissingAclWrongOwnerUnrecognizedEntriesAndPartialPermissions() {
        for (var acl : new ByteBuffer[]{descriptor(0), descriptor(7), descriptor(3).putInt(4, 0),
                descriptor(3).putInt(16, 0), descriptor(3).putInt(28, 12), descriptor(3).putInt(44, 1),
                descriptor(3).put(40, (byte) 5), descriptor(3).putShort(42, (short) 4),
                descriptor(3).putShort(34, (short) 27), descriptor(3).putShort(2, (short) 0), descriptor(3).put(21, (byte) 0),
                descriptor(3).put(21, (byte) 16), descriptor(3).put(20, (byte) 0)}) {
            assertThrows(IOException.class, () -> WindowsSecurity.validate(acl, USER, true));
        }
    }

    @Test
    void detectsReplacementsLinksAndWrongType() throws IOException {
        var info = ByteBuffer.allocate(52).order(ByteOrder.LITTLE_ENDIAN).putInt(40, 1);
        assertThrows(IOException.class, () -> WindowsHandle.identity(info, false));
        var first = WindowsHandle.identity(info.putInt(48, 10), false);
        assertEquals(first, WindowsHandle.identity(info.putLong(20, 9), false));
        assertNotEquals(first, WindowsHandle.identity(info.putInt(48, 11), false));
        assertThrows(IOException.class, () -> WindowsHandle.identity(info.putInt(40, 2), false));
        assertThrows(IOException.class, () -> WindowsHandle.identity(info, true));
        assertThrows(IOException.class, () -> WindowsHandle.identity(info.putInt(0, 0x410), true));
        assertNotNull(WindowsHandle.identity(info.putInt(0, 0x10), true));
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledOnOs(org.junit.jupiter.api.condition.OS.LINUX)
    void refusesNonWindowsFilesystemsAndMissingPlatformLibraries() {
        var path = Path.of(".").toAbsolutePath().normalize();
        assertThrows(IOException.class, () -> WindowsFiles.directoryId(path));
        assertThrows(IOException.class, () -> WindowsFiles.fileId(path.resolve(".")));
        assertThrows(IOException.class, () -> WindowsHandle.inspect(path.toString(), true));
    }

    @Test
    void rejectsRelativePaths() {
        var path = Path.of("relative");
        assertThrows(IOException.class, () -> WindowsFiles.directoryId(path));
        assertThrows(IOException.class, () -> WindowsFiles.fileId(path));
    }
}
