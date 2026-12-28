// SPDX-License-Identifier: EUPL-1.2
package dev.ocelle.pulse.runtime;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static org.junit.jupiter.api.Assertions.*;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandles;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class WindowsInputTest {
    // Exercise the real downcall signatures on Linux without loading a Windows library.
    private record Kernel(int status, int flags, int instances, int readable) {
        private MemorySegment standard(int id) {
            return id == -10 ? MemorySegment.ofAddress(42) : MemorySegment.NULL;
        }

        private int info(MemorySegment handle, MemorySegment mode, MemorySegment out, MemorySegment in,
                         MemorySegment count) {
            mode.set(JAVA_INT, 0, flags);
            count.set(JAVA_INT, 0, instances);
            return handle.address() == 42 && out.address() == 0 && in.address() == 0 ? status : 0;
        }

        private int peek(MemorySegment handle, MemorySegment buffer, int size, MemorySegment read,
                         MemorySegment available, MemorySegment left) {
            return handle.address() == 42 && buffer.address() == 0 && size == 0 ? readable : 0;
        }

        private MemorySegment stub(Arena arena, String name, FunctionDescriptor descriptor)
                throws ReflectiveOperationException {
            var target = MethodHandles.lookup().findVirtual(Kernel.class, name, descriptor.toMethodType());
            return Linker.nativeLinker().upcallStub(target.bindTo(this), descriptor, arena);
        }
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void missingWindowsProviderReportsOnlyAnUnsupportedCapability() {
        var failure = assertThrows(UnsupportedOperationException.class, () -> CodexPipe.isPipe('\\'));
        assertEquals("Windows input provider unavailable", failure.getMessage());
        assertNull(failure.getCause());
    }

    @Test
    void missingExportsFailClosedWithoutMaskingFatalErrors() {
        try (var arena = Arena.ofConfined()) {
            var failure = assertThrows(UnsupportedOperationException.class,
                    () -> WindowsInput.inspect(name -> Optional.empty(), arena));
            assertEquals("Cannot inspect supervisor input", failure.getMessage());
            assertNull(failure.getCause());
            var fatal = new AssertionError("unrecoverable");
            assertSame(fatal, assertThrows(AssertionError.class,
                    () -> WindowsInput.inspect(name -> { throw fatal; }, arena)));
        }
    }

    @ParameterizedTest
    @CsvSource({"1,1,1,1,true", "0,1,1,1,false", "1,0,1,1,false", "1,5,1,1,false",
            "1,1,2,1,false", "1,1,1,0,false"})
    void requiresReadableSingleInstanceBytePipe(int status, int flags, int count, int readable,
                                                boolean accepted) throws Exception {
        var kernel = new Kernel(status, flags, count, readable);
        var pointer = ADDRESS.withTargetLayout(JAVA_INT);
        try (var arena = Arena.ofConfined()) {
            var symbols = Map.of(
                    "GetStdHandle", kernel.stub(arena, "standard", FunctionDescriptor.of(ADDRESS, JAVA_INT)),
                    "GetNamedPipeInfo", kernel.stub(arena, "info",
                            FunctionDescriptor.of(JAVA_INT, ADDRESS, pointer, ADDRESS, ADDRESS, pointer)),
                    "PeekNamedPipe", kernel.stub(arena, "peek",
                            FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, ADDRESS, ADDRESS, ADDRESS)));
            assertEquals(accepted, WindowsInput.inspect(name -> Optional.ofNullable(symbols.get(name)), arena));
        }
    }
}
