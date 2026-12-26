package io.farfrontier.palemirror.frontier.v3.model.geometry;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ApproachClearingTest {
    private static final BlockPosition LOG = new BlockPosition(10, 64, 10);
    private static final ApproachClearing.Permission LEAVES = new ApproachClearing.Permission() {
        @Override public boolean removable(BlockPosition position, NavigationBlockState state) { return ApproachClearing.naturalLeaves(state); }
        @Override public boolean footing(SurfaceAnchor support) { return true; }
    };

    /** Flat ground at 63; a square crown of the given radius hangs at head height around the trunk. */
    private static PedestrianRouteGeometry grove(int radius, boolean planted, Set<BlockPosition> unknown) {
        var leaf = new NavigationCell(NavigationShape.FULL, true, Optional.of(new NavigationBlockState("minecraft:spruce_leaves",
                Map.of("distance", "1", "persistent", Boolean.toString(planted), "waterlogged", "false"))));
        return new PedestrianRouteGeometry() {
            private NavigationCell at(BlockPosition at) {
                if (at.y() < 64 || at.x() == LOG.x() && at.z() == LOG.z() && at.y() < 70) return NavigationCell.SOLID;
                return at.y() == 65 && Math.abs(at.x() - LOG.x()) <= radius && Math.abs(at.z() - LOG.z()) <= radius ? leaf : NavigationCell.AIR;
            }
            @Override public WorldBounds bounds() { return new WorldBounds(0, 0, 32, 32); }
            @Override public SurfaceAnchor supportAt(int x, int z) { return SurfaceAnchor.at(x, 63, z); }
            @Override public boolean clearanceKnown(SurfaceAnchor surface) { return true; }
            @Override public boolean blocked(SurfaceAnchor surface) {
                return !at(surface.support().offset(0, 1, 0)).equals(NavigationCell.AIR) || !at(surface.support().offset(0, 2, 0)).equals(NavigationCell.AIR);
            }
            @Override public Optional<NavigationCollisionView> collisions() {
                return Optional.of(at -> unknown.contains(at) ? Optional.empty() : Optional.of(at(at)));
            }
        };
    }
    private static Optional<ApproachClearing> find(PedestrianRouteGeometry geometry) {
        return ApproachClearing.find(geometry, LOG, BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN, 4, LEAVES);
    }

    @Test void oneLeafAtTheEdgeOfALowCrownOpensTheTrunk() {
        var clearing = find(grove(3, false, Set.of())).orElseThrow();
        assertEquals(1, clearing.blocks().size());
        assertEquals(clearing.opened().support().offset(0, 2, 0), clearing.blocks().getFirst());
        assertEquals(1, clearing.station().manhattanDistance(clearing.opened()));
        assertTrue(BlockInteractionReach.VANILLA_ADULT_PEDESTRIAN.contains(clearing.opened(), LOG));
    }

    @Test void aPlantedHedgeAnUnseenCellAndAWideCrownAreLeftAlone() {
        assertTrue(find(grove(3, true, Set.of())).isEmpty(), "placed leaves belong to somebody");
        assertTrue(find(grove(8, false, Set.of())).isEmpty(), "no open ground next to a place within reach");
        var edge = new HashSet<BlockPosition>();
        for (int x = 4; x <= 16; x++) for (int z = 4; z <= 16; z++) edge.add(new BlockPosition(x, 65, z));
        assertTrue(find(grove(3, false, edge)).isEmpty());
    }
}
