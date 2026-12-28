package io.farfrontier.palemirror.frontier.v3.model.agriculture;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import java.util.Optional;
import java.util.function.Function;

/** Whether a crop would stand in the open. A crown takes the light and the room above a field, however high it
 * hangs. Only known blocks shade: a height nobody has surveyed is no evidence of a tree. */
public final class OpenSky {
    /** Higher than any wild tree stands above the ground beside it. */
    public static final int HEIGHT = 40;
    /** @param block kind of the block known at a place, empty where nothing is known */
    public static boolean above(BlockPosition crop, Function<BlockPosition, Optional<String>> block) {
        for (int rise = 1; rise <= HEIGHT; rise++) if (block.apply(crop.offset(0, rise, 0)).filter(kind -> !free(kind)).isPresent()) return false;
        return true;
    }
    /** Leaves live within six blocks of a trunk. */
    private static final int LIVING = 6;
    private static final java.util.List<BlockPosition> AROUND = around();
    private static java.util.List<BlockPosition> around() {
        var result = new java.util.ArrayList<BlockPosition>(); var centre = new BlockPosition(0, 0, 0);
        for (int x = -LIVING; x <= LIVING; x++) for (int y = -LIVING; y <= LIVING; y++) for (int z = -LIVING; z <= LIVING; z++)
            if (Math.abs(x) + Math.abs(y) + Math.abs(z) <= LIVING) result.add(new BlockPosition(x, y, z));
        result.sort(java.util.Comparator.comparingLong(centre::manhattanDistance));
        return java.util.List.copyOf(result);
    }
    public static boolean trunkNear(BlockPosition leaves, Function<BlockPosition, Optional<String>> block) {
        return AROUND.stream().anyMatch(step -> block.apply(leaves.offset(step.x(), step.y(), step.z())).filter(kind -> kind.endsWith("_log")).isPresent());
    }
    /** The upper half of tall grass goes with the grass. */
    static boolean free(String kind) {
        return kind.equals("minecraft:air") || kind.equals("minecraft:cave_air") || GroundCover.covers(kind);
    }
    private OpenSky() { }
}
