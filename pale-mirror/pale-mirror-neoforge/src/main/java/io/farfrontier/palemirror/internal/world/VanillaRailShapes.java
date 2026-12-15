package io.farfrontier.palemirror.internal.world;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.properties.RailShape;

/** Shared vanilla shape conversion; route placement and persisted route policy stay with their owners. */
public final class VanillaRailShapes {
    private VanillaRailShapes() { }
    public static RailShape ascending(Direction direction) {
        return switch (direction) {
            case NORTH -> RailShape.ASCENDING_NORTH;
            case SOUTH -> RailShape.ASCENDING_SOUTH;
            case EAST -> RailShape.ASCENDING_EAST;
            case WEST -> RailShape.ASCENDING_WEST;
            default -> throw new IllegalArgumentException("Rail direction must be horizontal");
        };
    }
    public static RailShape curve(Direction first, Direction second) {
        boolean north = first == Direction.NORTH || second == Direction.NORTH;
        boolean south = first == Direction.SOUTH || second == Direction.SOUTH;
        boolean east = first == Direction.EAST || second == Direction.EAST;
        if (south && east) return RailShape.SOUTH_EAST; if (south) return RailShape.SOUTH_WEST;
        if (north && east) return RailShape.NORTH_EAST; return RailShape.NORTH_WEST;
    }
}
