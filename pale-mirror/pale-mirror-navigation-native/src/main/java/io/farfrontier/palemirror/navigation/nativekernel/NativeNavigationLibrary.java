package io.farfrontier.palemirror.navigation.nativekernel;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.nio.file.Path;
import java.util.Objects;

/** Process-local C ABI transport. The caller owns library/query lifetimes;
 * this class has no Minecraft, geometry, scheduling or economic policy. */
public final class NativeNavigationLibrary implements AutoCloseable {
    public static final int ABI_VERSION = 1;
    private final Arena arena = Arena.ofShared();
    private final Linker linker = Linker.nativeLinker();
    private final SymbolLookup symbols;

    public NativeNavigationLibrary(Path library) {
        try {
            symbols = SymbolLookup.libraryLookup(Objects.requireNonNull(library).toAbsolutePath(), arena);
            var version = bind("pm_nav_abi_version", FunctionDescriptor.of(ValueLayout.JAVA_INT));
            int actual = (int) version.invokeExact();
            if (actual != ABI_VERSION)
                throw new IllegalStateException("navigation ABI mismatch: expected " + ABI_VERSION + ", found " + actual);
        } catch (Throwable failure) {
            arena.close();
            if (failure instanceof Error error) throw error;
            throw new IllegalStateException("cannot load native navigation library: " + library, failure);
        }
    }

    public MethodHandle bind(String name, FunctionDescriptor signature) {
        return linker.downcallHandle(symbols.find(name)
                .orElseThrow(() -> new IllegalStateException("navigation ABI symbol missing: " + name)), signature);
    }

    @Override public void close() { arena.close(); }
}
