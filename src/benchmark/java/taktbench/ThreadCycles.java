package taktbench;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;

final class ThreadCycles {
    private static final Linker LINK = Linker.nativeLinker();
    private static final MethodHandle READ =
            LINK.downcallHandle(
                    SymbolLookup.libraryLookup("kernel32", Arena.global())
                            .findOrThrow("QueryThreadCycleTime"),
                    FunctionDescriptor.of(
                            ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
    // Windows pseudo-handle for the calling thread
    private static final MemorySegment THREAD = MemorySegment.ofAddress(-2L);
    private static final MemorySegment OUT = Arena.global().allocate(ValueLayout.JAVA_LONG);

    private ThreadCycles() {}

    static long read() {
        try {
            if ((int) READ.invokeExact(THREAD, OUT) == 0)
                throw new IllegalStateException("QueryThreadCycleTime failed");
            return OUT.get(ValueLayout.JAVA_LONG, 0);
        } catch (Throwable failure) {
            throw new IllegalStateException("Cannot read server thread cycles", failure);
        }
    }
}
