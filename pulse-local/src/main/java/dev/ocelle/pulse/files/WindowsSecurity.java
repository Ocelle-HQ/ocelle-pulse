// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.files;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.HexFormat;

/** Parse only ordinary allow entries in a self-relative Windows security descriptor. */
final class WindowsSecurity {
    private static final String SYSTEM = "010100000000000512000000";
    private static final String ADMINISTRATORS = "01020000000000052000000020020000";
    private static final int FILE_ALL_ACCESS = 0x1f01ff;
    private static final int INHERITED_ACE = 0x10;
    private static final int CHILDREN = 3;

    private WindowsSecurity() {}

    static String sid(ByteBuffer bytes, int offset) throws IOException {
        int count = Byte.toUnsignedInt(bytes.get(offset + 1));
        require(bytes.get(offset) == 1 && count > 0 && count <= 15);
        byte[] value = new byte[8 + 4 * count];
        bytes.get(offset, value);
        return HexFormat.of().formatHex(value);
    }

    static void validate(ByteBuffer bytes, String user, boolean directory) throws IOException {
        int owner = bytes.getInt(4);
        int acl = bytes.getInt(16);
        require((bytes.getShort(2) & 0x8004) == 0x8004 && owner >= 20 && acl >= 20);
        require(user.equals(sid(bytes, owner)));
        int end = acl + Short.toUnsignedInt(bytes.getShort(acl + 2));
        int count = Short.toUnsignedInt(bytes.getShort(acl + 4));
        int entry = acl + 8;
        boolean privateAccess = false;
        for (int i = 0; i < count; i++) {
            require(bytes.get(entry) == 0);
            String trustee = sid(bytes, entry + 8);
            int size = Short.toUnsignedInt(bytes.getShort(entry + 2));
            require(size == 8 + trustee.length() / 2 && entry + size <= end);
            if (user.equals(trustee)) {
                int flags = Byte.toUnsignedInt(bytes.get(entry + 1)) & ~INHERITED_ACE;
                int access = bytes.getInt(entry + 4);
                privateAccess |= flags == (directory ? CHILDREN : 0) && (access & FILE_ALL_ACCESS) == FILE_ALL_ACCESS;
            } else {
                require(SYSTEM.equals(trustee) || ADMINISTRATORS.equals(trustee));
            }
            entry += size;
        }
        require(privateAccess);
    }

    static void require(boolean valid) throws IOException {
        if (!valid) {
            throw new IOException("Expected a private Windows entry");
        }
    }
}
