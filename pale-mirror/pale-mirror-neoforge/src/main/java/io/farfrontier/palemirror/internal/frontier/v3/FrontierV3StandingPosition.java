package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * Read-only conversion from a canonical floor anchor to the first place a body may stand.
 *
 * <p>Frontier's {@link BlockPosition} is a semantic floor-cell coordinate: a route carpet,
 * infection overlay, slab or ordinary block belongs at that coordinate, while an entity's feet
 * belong in the first clear cell above it. Exact HOT/COLD hand-off preserves that floor anchor
 * and never chooses another column. Minecraft remains the collision authority after spawn.</p>
 */
final class FrontierV3StandingPosition {
    private FrontierV3StandingPosition() { }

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

    /** Revalidate a retained actual pose using loaded native shapes, without choosing a new contact. */
    static boolean supportsContact(ServerLevel level,
            io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact contact,
            io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile profile) {
        var observed = new java.util.HashMap<BlockPosition, java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell>>();
        io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCollisionView view = position -> observed.computeIfAbsent(position,
                key -> FrontierV3NavigationShapes.capture(level, key).cell());
        return io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBodyGeometry.supports(view, profile, contact);
    }
}
