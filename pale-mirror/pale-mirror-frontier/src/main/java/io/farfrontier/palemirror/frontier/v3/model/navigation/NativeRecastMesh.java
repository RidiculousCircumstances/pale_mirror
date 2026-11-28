package io.farfrontier.palemirror.frontier.v3.model.navigation;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/** One immutable Detour mesh. The owner closes it after it leaves the working set. */
final class NativeRecastMesh implements AutoCloseable {
    private static final int MAX_POINTS = 1024;
    private static final int ABI_VERSION = 2;
    private static final String BUNDLED_LINUX_LIBRARY = "/pale_mirror_native/recast/linux-x86_64/libpale_mirror_recast.so";
    private static boolean bundledLoaded;
    private static final ThreadLocal<float[]> OUTPUT = ThreadLocal.withInitial(() -> new float[1 + MAX_POINTS * 3]);

    enum Status { FOUND, NO_PATH, UNMAPPED_ENDPOINT, LIMIT, RETIRED }

    record PathResult(Status status, int target, float[] coordinates) { }
    static final class Tile {
        private final byte[] data;
        private Tile(byte[] data) { this.data = data; }
        int bytes() { return data.length; }
    }

    private final int tileBytes;
    private long address;
    private int queries;
    private boolean retired;

    private NativeRecastMesh(List<Tile> tiles) {
        var data = tiles.stream().map(tile -> tile.data).toArray(byte[][]::new);
        tileBytes = tiles.stream().mapToInt(Tile::bytes).sum();
        address = open0(data);
    }

    static NativeRecastMesh assemble(List<Tile> tiles) { return new NativeRecastMesh(tiles); }

    static void load(Path library) {
        System.load(library.toAbsolutePath().toString());
        if (abiVersion0() != ABI_VERSION) throw new IllegalStateException("Pale Mirror Recast ABI mismatch");
    }

    static boolean bundledAvailable() {
        var os = System.getProperty("os.name");
        var arch = System.getProperty("os.arch");
        return os.equals("Linux") && (arch.equals("amd64") || arch.equals("x86_64"))
                && NativeRecastMesh.class.getResource(BUNDLED_LINUX_LIBRARY) != null;
    }

    static synchronized void loadBundled() {
        if (bundledLoaded) return;
        if (!bundledAvailable()) throw new IllegalStateException("This Pale Mirror artifact has no Recast library for this platform");
        try (var resource = NativeRecastMesh.class.getResourceAsStream(BUNDLED_LINUX_LIBRARY)) {
            if (resource == null) throw new IllegalStateException("The Pale Mirror artifact does not contain Recast");
            Path extracted = Files.createTempFile("pale-mirror-recast-", ".so");
            try {
                Files.copy(resource, extracted, StandardCopyOption.REPLACE_EXISTING);
                load(extracted);
                bundledLoaded = true;
            } finally {
                Files.deleteIfExists(extracted);
            }
        } catch (IOException failure) {
            throw new IllegalStateException("Cannot extract Pale Mirror Recast", failure);
        }
    }

    /** Solid collision boxes use window-relative coordinates and an explicit support flag. */
    static Optional<Tile> bake(float[] solids, int tileX, int tileZ, int minimumY, int windowHeight, UnitNavigationProfile profile) {
        byte[] data = bake0(solids, tileX, tileZ, minimumY, windowHeight, (float) profile.height(), (float) (profile.width() / 2),
                profile.stepUpBlocks());
        return data.length == 0 ? Optional.empty() : Optional.of(new Tile(data));
    }

    PathResult query(float[] endpointsAndExtents) {
        if (endpointsAndExtents.length < 9 || endpointsAndExtents.length % 3 != 0)
            throw new IllegalArgumentException("Detour query requires points and extents");
        long handle = acquire();
        if (handle == 0) return new PathResult(Status.RETIRED, -1, new float[0]);
        try {
            float[] points = OUTPUT.get();
            int count = query0(handle, endpointsAndExtents, points);
            return switch (count) {
                case 0 -> new PathResult(Status.NO_PATH, -1, new float[0]);
                case -1 -> new PathResult(Status.UNMAPPED_ENDPOINT, -1, new float[0]);
                case -2 -> new PathResult(Status.LIMIT, -1, new float[0]);
                default -> new PathResult(Status.FOUND, (int) points[0], Arrays.copyOfRange(points, 1, 1 + count * 3));
            };
        } finally {
            release();
        }
    }

    int tileBytes() { return tileBytes; }

    private synchronized long acquire() {
        if (retired) return 0;
        queries++;
        return address;
    }

    private synchronized void release() {
        queries--;
        freeWhenIdle();
    }

    @Override public synchronized void close() {
        retired = true;
        freeWhenIdle();
    }

    private void freeWhenIdle() {
        if (retired && queries == 0 && address != 0) {
            close0(address);
            address = 0;
        }
    }

    private static native int abiVersion0();
    private static native byte[] bake0(float[] solids, int tileX, int tileZ, int minimumY, int windowHeight,
                                       float heightBlocks, float radius, float climb);
    private static native long open0(byte[][] tileData);
    private static native int query0(long address, float[] endpointsAndExtents, float[] points);
    private static native void close0(long address);
}
