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
        for (int rise = 1; rise <= HEIGHT; rise++) if (block.apply(crop.offset(0, rise, 0)).filter(OpenSky::shades).isPresent()) return false;
        return true;
    }
    /** The upper half of tall grass goes with the grass. */
    private static boolean shades(String kind) {
        return !kind.equals("minecraft:air") && !kind.equals("minecraft:cave_air") && !GroundCover.covers(kind);
    }
    private OpenSky() { }
}
