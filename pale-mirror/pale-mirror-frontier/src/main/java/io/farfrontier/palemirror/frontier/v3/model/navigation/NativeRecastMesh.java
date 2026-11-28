package io.farfrontier.palemirror.frontier.v3.model.navigation;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Optional;

/** One immutable Detour mesh. The owner closes it after it leaves the working set. */
final class NativeRecastMesh implements AutoCloseable {
    private static final int MAX_POINTS = 1024;
    private static final ThreadLocal<float[]> OUTPUT = ThreadLocal.withInitial(() -> new float[MAX_POINTS * 3]);

    enum Status { FOUND, NO_PATH, UNMAPPED_ENDPOINT, LIMIT, RETIRED }

    record PathResult(Status status, float[] coordinates) { }

    private final int tileBytes;
    private long address;
    private int queries;
    private boolean retired;

    private NativeRecastMesh(byte[] data) {
        address = open0(data);
        tileBytes = data.length;
    }

    static void load(Path library) {
        System.load(library.toAbsolutePath().toString());
    }

    /** Solid collision boxes use window-relative coordinates and an explicit support flag. */
    static Optional<NativeRecastMesh> bake(float[] solids, int width, int height, int depth, UnitNavigationProfile profile) {
        byte[] data = bake0(solids, width, height, depth, (float) profile.height(), (float) (profile.width() / 2),
                profile.stepUpBlocks());
        return data.length == 0 ? Optional.empty() : Optional.of(new NativeRecastMesh(data));
    }

    PathResult query(float[] endpointsAndExtents) {
        if (endpointsAndExtents.length != 9) throw new IllegalArgumentException("Detour query requires two points and extents");
        long handle = acquire();
        if (handle == 0) return new PathResult(Status.RETIRED, new float[0]);
        try {
            float[] points = OUTPUT.get();
            int count = query0(handle, endpointsAndExtents, points);
            return switch (count) {
                case 0 -> new PathResult(Status.NO_PATH, new float[0]);
                case -1 -> new PathResult(Status.UNMAPPED_ENDPOINT, new float[0]);
                case -2 -> new PathResult(Status.LIMIT, new float[0]);
                default -> new PathResult(Status.FOUND, Arrays.copyOf(points, count * 3));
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

    private static native byte[] bake0(float[] solids, int width, int height, int depth,
                                       float heightBlocks, float radius, float climb);
    private static native long open0(byte[] data);
    private static native int query0(long address, float[] endpointsAndExtents, float[] points);
    private static native void close0(long address);
}
