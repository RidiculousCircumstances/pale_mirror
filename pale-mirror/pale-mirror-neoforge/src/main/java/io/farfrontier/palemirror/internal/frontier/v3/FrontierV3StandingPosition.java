package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Read-only conversion from a canonical floor anchor to the first place a body may stand.
 *
 * <p>Frontier's {@link BlockPosition} is a semantic floor-cell coordinate: a route carpet,
 * infection overlay, slab or ordinary block belongs at that coordinate, while an entity's feet
 * belong in the first clear cell above it. Exact HOT/COLD hand-off preserves that floor anchor
 * and never chooses another column. Minecraft remains the collision authority after spawn.</p>
 */
final class FrontierV3StandingPosition {
    private static final int MAX_LEGACY_VERTICAL_SEARCH = 8;

    private FrontierV3StandingPosition() { }

    /**
     * Transitional adapter for the historical ambient actor record.
     *
     * <p>That record still carries an untyped position which may be old feet-air data or a
     * support cell. New route, scene and transport code must use {@link #aboveExactFloor}; this
     * method is deliberately kept out of those providers until the actor/ambient schema has one
     * typed body/surface migration. It must never become a new caller's convenience fallback.</p>
     */
    @Deprecated(forRemoval = true)
    static BlockPos aboveFloor(ServerLevel level, BlockPosition anchor) {
        return aboveFloor(level, new BlockPos(anchor.x(), anchor.y(), anchor.z()));
    }

    @Deprecated(forRemoval = true)
    static BlockPos aboveFloor(ServerLevel level, BlockPos anchor) {
        if (!FrontierV3LoadedWorld.ready(level, anchor)) return null;
        BlockPos direct = aboveExactFloor(level, anchor);
        if (direct != null) return direct;
        return firstLegacyStandingPosition(level, anchor,
                level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, anchor.getX(), anchor.getZ()));
    }

    /** Resolves only the two-cell-clear position directly above an exact semantic floor cell. */
    static BlockPos aboveExactFloor(ServerLevel level, BlockPosition anchor) {
        return aboveExactFloor(level, new BlockPos(anchor.x(), anchor.y(), anchor.z()));
    }

    static BlockPos aboveExactFloor(ServerLevel level, BlockPos anchor) {
        if (!FrontierV3LoadedWorld.ready(level, anchor)) return null;
        BlockPos feet = anchor.above();
        if (!FrontierV3LoadedWorld.ready(level, feet)) return null;
        // A thin route or infection surface is physical geometry.  The retained support is
        // therefore the only legal floor: never climb a player obstruction or consult a
        // heightmap to invent a different world datum for the same canonical cursor.
        return hasPhysicalSupport(level, anchor) && clearExactBodyCell(level, feet)
                && clearExactBodyCell(level, feet.above()) ? feet : null;
    }

    /** Exact current native shape for the producer-declared body, including side
     * panels in an open passage. Does not open doors or choose another floor. */
    static BlockPos aboveExactFloor(ServerLevel level, BlockPos anchor,
            io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile profile) {
        java.util.Objects.requireNonNull(profile);
        if (!FrontierV3LoadedWorld.ready(level, anchor)) return null;
        var observed = new java.util.HashMap<BlockPosition, java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell>>();
        io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCollisionView view = position -> observed.computeIfAbsent(position,
                key -> FrontierV3NavigationShapes.capture(level, key).cell());
        var support = new io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor(
                new BlockPosition(anchor.getX(), anchor.getY(), anchor.getZ()));
        return io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBodyGeometry.contacts(view,support,profile,.5D,.5D).isEmpty()
                ? null : anchor.above();
    }

    static boolean hasExactStandingColumn(ServerLevel level, BlockPosition anchor,
            io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile profile) {
        return aboveExactFloor(level,new BlockPos(anchor.x(),anchor.y(),anchor.z()),profile)!=null;
    }

    /** Revalidate a retained actual pose using loaded native shapes, without choosing a new contact. */
    static boolean supportsContact(ServerLevel level,
            io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact contact,
            io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile profile) {
        var observed = new java.util.HashMap<BlockPosition, java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell>>();
        io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCollisionView view = position -> observed.computeIfAbsent(position,
                key -> FrontierV3NavigationShapes.capture(level, key).cell());
        return io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBodyGeometry.supports(view, profile, contact);
    }

    private static BlockPos firstLegacyStandingPosition(ServerLevel level, BlockPos anchor, int startY) {
        for (int y = startY; y <= startY + MAX_LEGACY_VERTICAL_SEARCH; y++) {
            BlockPos candidate = new BlockPos(anchor.getX(), y, anchor.getZ());
            if (!FrontierV3LoadedWorld.ready(level, candidate)) return null;
            if (level.getBlockState(candidate).isAir() && level.getBlockState(candidate.above()).isAir()
                    && !level.getBlockState(candidate.below()).isAir()) return candidate;
        }
        return null;
    }

    /** The exact canonical body column, without accepting a new floor on top of an obstruction. */
    static boolean hasExactHeadroom(ServerLevel level, BlockPosition anchor) {
        BlockPos floor = new BlockPos(anchor.x(), anchor.y(), anchor.z());
        return FrontierV3LoadedWorld.ready(level, floor) && clearExactBodyCell(level, floor.above()) && clearExactBodyCell(level, floor.above(2));
    }

    /** A retained movement cursor needs its exact physical support as well as two clear body cells. */
    static boolean hasExactStandingColumn(ServerLevel level, BlockPosition anchor) {
        BlockPos floor = new BlockPos(anchor.x(), anchor.y(), anchor.z());
        return FrontierV3LoadedWorld.ready(level, floor) && hasPhysicalSupport(level, floor)
                && clearExactBodyCell(level, floor.above()) && clearExactBodyCell(level, floor.above(2));
    }

    /**
     * Harvest compatibility entry point. Standing clearance is shared with ambient admission:
     * changing activity does not make a collision-free crop become an obstruction.
     */
    static BlockPos aboveExactHarvestFieldFloor(ServerLevel level, BlockPos anchor) {
        return aboveExactFloor(level, anchor);
    }

    static boolean hasExactHarvestFieldStandingColumn(ServerLevel level, BlockPosition anchor) {
        return hasExactStandingColumn(level, anchor);
    }

    /**
     * An infection/route overlay is a thin physical surface, not a substitute floor or a wall.
     * It may occupy the retained feet cell while an entity takes the matching bounded vertical
     * collision step.  Anything taller remains an exact-edge obstruction; this never accepts a
     * player block by climbing it or by choosing a neighbouring column.
     */
    private static boolean clearExactBodyCell(ServerLevel level, BlockPos position) {
        // Admission and shared navigation consume the same native safety/shape facts.
        // Empty collision alone is insufficient (fire/fluids); an air/crop whitelist,
        // however, incorrectly refuses safe decorations such as a wall torch overhead.
        return shape(level, position).filter(cell -> cell.dry()
                && cell.shape().boxes().stream().allMatch(box -> box.maxY() <= 0.125D)).isPresent();
    }

    /** A non-air decorative or pass-through block (notably a crop) is never a body support. */
    private static boolean hasPhysicalSupport(ServerLevel level, BlockPos position) {
        return shape(level, position).filter(cell -> cell.dry()
                && cell.shape().topAt(.5D, .5D).isPresent()).isPresent();
    }

    private static java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell> shape(
            ServerLevel level, BlockPos position) {
        return FrontierV3NavigationShapes.capture(level,
                new BlockPosition(position.getX(), position.getY(), position.getZ())).cell();
    }

}
