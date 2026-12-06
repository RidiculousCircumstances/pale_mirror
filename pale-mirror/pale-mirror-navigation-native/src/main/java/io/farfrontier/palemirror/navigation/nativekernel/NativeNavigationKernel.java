package io.farfrontier.palemirror.navigation.nativekernel;

import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.lang.ref.Cleaner;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Supplier;

/** Bounded synchronous transport on the caller's existing worker thread. */
public final class NativeNavigationKernel {
    private static final Cleaner CLEANER = Cleaner.create();
    private static final LongAdder EXPORT_NANOS = new LongAdder(), EXPORT_BYTES = new LongAdder(), EXPORTS = new LongAdder(), HITS = new LongAdder(), NATIVE_NANOS = new LongAdder();
    public record Diagnostic(long exportNanos, long exportBytes, long exports, long hits, long nativeNanos) { }
    public static Diagnostic diagnostic() { return new Diagnostic(EXPORT_NANOS.sum(), EXPORT_BYTES.sum(), EXPORTS.sum(), HITS.sum(), NATIVE_NANOS.sum()); }
    public static void cacheHit() { HITS.increment(); }
    public record Exported(Handle handle, int bytes) { }

    private static final ThreadLocal<MemorySegment> OUTPUT = ThreadLocal.withInitial(() -> Arena.ofAuto().allocate(1024 * 1024, 8));
    private final NativeNavigationLibrary library;
    private final MethodHandle create, attach, step, resetBatch, release, error;
    private static final class Holder { static final NativeNavigationKernel INSTANCE = load(); }
    public static NativeNavigationKernel shared() { return Holder.INSTANCE; }

    public NativeNavigationKernel(Path path) {
        library = new NativeNavigationLibrary(path);
        create = library.bind("pm_nav_create", FunctionDescriptor.of(ValueLayout.JAVA_LONG,
                ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG));
        attach = library.bind("pm_nav_attach", FunctionDescriptor.of(ValueLayout.JAVA_INT,
                ValueLayout.JAVA_LONG, ValueLayout.JAVA_LONG));
        step = library.bind("pm_nav_step", FunctionDescriptor.of(ValueLayout.JAVA_INT,
                ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG));
        resetBatch = library.bind("pm_nav_batch_reset", FunctionDescriptor.of(ValueLayout.JAVA_INT,
                ValueLayout.JAVA_LONG, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG));
        release = library.bind("pm_nav_release", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_LONG));
        error = library.bind("pm_nav_error", FunctionDescriptor.of(ValueLayout.JAVA_INT,
                ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
    }
    private static NativeNavigationKernel load() {
        String override = System.getProperty("pale_mirror.navigation.library");
        if (override != null) return new NativeNavigationKernel(Path.of(override));
        String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        String platform = os.contains("linux") ? "linux" : os.contains("mac") ? "macos" : os.contains("win") ? "windows" : "unsupported";
        String arch = switch (System.getProperty("os.arch")) {
            case "amd64", "x86_64" -> "x86_64";
            case "aarch64", "arm64" -> "aarch64";
            default -> "unsupported";
        };
        String name = platform.equals("windows") ? "pm_navigation.dll" : platform.equals("macos") ? "libpm_navigation.dylib" : "libpm_navigation.so";
        String resource = "/META-INF/pale-mirror/native/" + platform + "-" + arch + "/" + name;
        try (var stream = NativeNavigationKernel.class.getResourceAsStream(resource)) {
            if (stream == null) throw new IllegalStateException("native navigation is not packaged for " + platform + "-" + arch);
            byte[] bytes = stream.readAllBytes();
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            Path directory = Path.of(System.getProperty("pale_mirror.native.cache_dir", System.getProperty("java.io.tmpdir")), "pale-mirror-native", hash);
            Files.createDirectories(directory);
            Path destination = directory.resolve(name);
            if (!Files.exists(destination)) {
                Path temporary = Files.createTempFile(directory, "extract-", ".tmp");
                try {
                    Files.write(temporary, bytes);
                    try { Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE); }
                    catch (FileAlreadyExistsException ignored) { }
                } finally { Files.deleteIfExists(temporary); }
            }
            return new NativeNavigationKernel(destination);
        } catch (Exception failure) { throw new IllegalStateException("cannot extract native navigation " + resource, failure); }
    }
    public Handle create(int kind, byte[] packet) {
        try (var arena = Arena.ofConfined()) {
            var input = arena.allocateFrom(ValueLayout.JAVA_BYTE, packet);
            long id = (long) create.invokeExact(kind, input, (long) packet.length);
            if (id == 0) throw lastError();
            return new Handle(this, id);
        } catch (Throwable failure) { throw unchecked(failure); }
    }
    /** Only a completed batch may be replaced; its captured input stays unchanged. */
    public void resetBatch(Handle query, byte[] packet) {
        synchronized (query) {
            try (var arena = Arena.ofConfined()) {
                var input = arena.allocateFrom(ValueLayout.JAVA_BYTE, packet);
                if ((int) resetBatch.invokeExact(query.id(), input, (long) packet.length) != 1) throw lastError();
            } catch (Throwable failure) { throw unchecked(failure); }
        }
    }
    /** Transport preparation timing stays outside the deterministic frontier model. */
    public Exported export(int kind, Supplier<byte[]> encode) {
        long began = System.nanoTime();
        try {
            byte[] packet = encode.get();
            var handle = create(kind, packet);
            EXPORTS.increment(); EXPORT_BYTES.add(packet.length);
            return new Exported(handle, packet.length);
        } finally { EXPORT_NANOS.add(System.nanoTime() - began); }
    }
    public boolean tryAttach(Handle query, Handle facts) {
        synchronized (query) { synchronized (facts) {
            if (facts.value.get() == 0) return false;
            try { if ((int) attach.invokeExact(query.id(), facts.id()) != 1) throw lastError(); return true; }
            catch (Throwable failure) { throw unchecked(failure); }
        } }
    }
    /** Response is valid until the next step on this thread; decode before yielding. */
    public ByteBuffer step(Handle query, int budget, int maximumNodes) {
        long began = System.nanoTime();
        try { synchronized (query) {
            try {
                if (maximumNodes < 1 || maximumNodes > 32768) throw new IllegalArgumentException("native node bound exceeded");
                var output = OUTPUT.get();
                long capacity = output.byteSize();
                int written = (int) step.invokeExact(query.id(), budget, output, capacity);
                if (written == 0) throw lastError();
                return output.asSlice(0, written).asByteBuffer().order(ByteOrder.LITTLE_ENDIAN);
            } catch (Throwable failure) { throw unchecked(failure); }
        } } finally { NATIVE_NANOS.add(System.nanoTime() - began); }
    }
    private IllegalStateException lastError() {
        try (var arena = Arena.ofConfined()) {
            var output = arena.allocate(4096);
            int length = (int) error.invokeExact(output, 4096);
            return new IllegalStateException(new String(output.asSlice(0, length).toArray(ValueLayout.JAVA_BYTE), java.nio.charset.StandardCharsets.UTF_8));
        } catch (Throwable failure) { return new IllegalStateException("cannot read native navigation failure", failure); }
    }
    private void release(long id) {
        try { if ((int) release.invokeExact(id) != 1) throw lastError(); }
        catch (Throwable failure) { throw unchecked(failure); }
    }
    private static RuntimeException unchecked(Throwable failure) {
        if (failure instanceof Error error) throw error;
        return failure instanceof RuntimeException runtime ? runtime : new IllegalStateException("native navigation transport failed", failure);
    }
    private record Releaser(NativeNavigationKernel kernel, AtomicLong id) implements Runnable {
        @Override public void run() { long value = id.getAndSet(0); if (value != 0) kernel.release(value); }
    }
    public static final class Handle implements AutoCloseable {
        private final AtomicLong value;
        private final Cleaner.Cleanable cleanup;
        private Handle(NativeNavigationKernel kernel, long id) {
            value = new AtomicLong(id); cleanup = CLEANER.register(this, new Releaser(kernel, value));
        }
        private long id() { long id = value.get(); if (id == 0) throw new IllegalStateException("native navigation handle closed"); return id; }
        @Override public synchronized void close() { cleanup.clean(); }
    }
}
