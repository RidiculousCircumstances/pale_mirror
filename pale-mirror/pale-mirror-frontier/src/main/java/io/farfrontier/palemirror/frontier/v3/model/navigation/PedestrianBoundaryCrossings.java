package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.*;

/** Exact one-hop witnesses incident to a component, before the neighboring
 * graph is needed. Compact values retain no geometry or regional image. */
final class PedestrianBoundaryCrossings {
    record Hop(SurfaceAnchor reached, SurfaceAnchor neighbor) { }
    private static final int MAX_HOPS = 4 * PedestrianRegion.SIDE
            * PedestrianRegionBuild.MAX_LEVELS * PedestrianRegionBuild.MAX_LEVELS;
    private final IntArrayList[] directions = {new IntArrayList(), new IntArrayList(), new IntArrayList(), new IntArrayList()};
    private int count;
    private boolean frozen;
    boolean add(int direction, SurfaceAnchor from, SurfaceAnchor to) {
        if (frozen) throw new IllegalStateException("crossing builder already published");
        if (count == MAX_HOPS) return false;
        var values = directions[direction];
        values.add(Math.floorMod(from.z(), 16) * 16 + Math.floorMod(from.x(), 16));
        values.add(from.y()); values.add(to.y()); count++; return true;
    }
    List<List<Hop>> freeze(PedestrianRegion.Tile tile) {
        frozen = true;
        var result = new ArrayList<List<Hop>>(4);
        for (int d = 0; d < 4; d++) result.add(directions[d].isEmpty() ? List.of()
                : new Packed(tile, d, directions[d].elements(), directions[d].size()));
        return List.copyOf(result);
    }
    private static Hop hop(PedestrianRegion.Tile tile, int direction, int cell, int fromY, int toY) {
        int x = tile.x() * 16 + cell % 16, z = tile.z() * 16 + cell / 16;
        return new Hop(SurfaceAnchor.at(x, fromY, z), SurfaceAnchor.at(x + (direction == 0 ? 1 : direction == 2 ? -1 : 0),
                toY, z + (direction == 1 ? 1 : direction == 3 ? -1 : 0)));
    }
    private static final class Packed extends AbstractList<Hop> implements RandomAccess {
        final PedestrianRegion.Tile tile; final int direction; final int[] values; final int length;
        Packed(PedestrianRegion.Tile tile, int direction, int[] values, int length) { this.tile = tile; this.direction = direction; this.values = values; this.length = length; }
        public int size() { return length / 3; }
        public Hop get(int index) {
            int at = Objects.checkIndex(index, size()) * 3;
            return hop(tile, direction, values[at], values[at + 1], values[at + 2]);
        }
    }
    private static final class Plane extends AbstractList<Hop> implements RandomAccess {
        final PedestrianRegion.Tile tile; final int direction, y;
        Plane(PedestrianRegion.Tile tile, int direction, int y) { this.tile = tile; this.direction = direction; this.y = y; }
        public int size() { return 16; }
        public Hop get(int index) {
            Objects.checkIndex(index, size());
            int x = direction == 0 ? 15 : direction == 2 ? 0 : index;
            int z = direction == 1 ? 15 : direction == 3 ? 0 : index;
            return hop(tile, direction, z * 16 + x, y, y);
        }
    }
    static int retainedBytes(List<Hop> values) {
        return values instanceof Packed packed ? 64 + 4 * packed.values.length : values instanceof Plane ? 48 : 16;
    }
    static List<List<Hop>> plane(PedestrianRegion.Tile tile, int y, WorldBounds bounds) {
        var result = new ArrayList<List<Hop>>(4);
        for (int d = 0; d < 4; d++) {
            var list = new Plane(tile, d, y);
            result.add(bounds.contains(list.getFirst().neighbor().support()) ? list : List.of());
        }
        return List.copyOf(result);
    }
}
