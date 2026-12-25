package io.farfrontier.palemirror.frontier.v3.model.geometry;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Objects;
import java.util.function.IntFunction;

/** Immutable raw geometry shared by Java readers and the native encoder.
 * Index order is y, z, x; no unit profile, route or reader is retained. */
public final class NavigationGeometryBand {
    public static final int HEIGHT = 4;
    public static final int SIZE = 16 * HEIGHT * 16;
    private final NavigationBlockFacts[] palette;
    private final short[] indices;

    private NavigationGeometryBand(NavigationBlockFacts[] palette, short[] indices) {
        this.palette = palette;
        this.indices = indices;
    }

    public static NavigationGeometryBand capture(IntFunction<NavigationBlockFacts> read) {
        var entries = new ArrayList<NavigationBlockFacts>();
        var ids = new HashMap<NavigationBlockFacts, Short>();
        var indices = new short[SIZE];
        for (int i = 0; i < SIZE; i++) {
            var fact = Objects.requireNonNull(read.apply(i));
            var id = ids.get(fact);
            if (id == null) {
                id = (short) entries.size();
                entries.add(fact);
                ids.put(fact, id);
            }
            indices[i] = id;
        }
        return new NavigationGeometryBand(entries.toArray(NavigationBlockFacts[]::new), indices);
    }

    public int paletteSize() { return palette.length; }
    public NavigationBlockFacts paletteEntry(int id) { return palette[id]; }
    public int paletteIndex(int offset) { return Short.toUnsignedInt(indices[offset]); }
    public NavigationBlockFacts facts(int offset) { return palette[paletteIndex(offset)]; }
}
