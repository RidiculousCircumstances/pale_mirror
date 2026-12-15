package io.farfrontier.palemirror.internal.world;

import io.farfrontier.palemirror.internal.adapter.FreightServiceStatus;
import org.junit.jupiter.api.Test;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.properties.RailShape;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ManagedRailwayRuntimeTest {
    @Test
    void railShapesPreserveCardinalSlopesAndOrderedCurvePairs() {
        var directions = new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST};
        var slopes = new RailShape[]{RailShape.ASCENDING_NORTH, RailShape.ASCENDING_SOUTH,
                RailShape.ASCENDING_EAST, RailShape.ASCENDING_WEST};
        var nw = RailShape.NORTH_WEST; var sw = RailShape.SOUTH_WEST;
        var ne = RailShape.NORTH_EAST; var se = RailShape.SOUTH_EAST;
        var curves = new RailShape[][]{{nw, sw, ne, nw}, {sw, sw, se, sw},
                {ne, se, nw, nw}, {nw, sw, nw, nw}};
        for (int i = 0; i < directions.length; i++) {
            assertEquals(slopes[i], VanillaRailShapes.ascending(directions[i]));
            for (int j = 0; j < directions.length; j++)
                assertEquals(curves[i][j], VanillaRailShapes.curve(directions[i], directions[j]));
        }
        assertThrows(IllegalArgumentException.class, () -> VanillaRailShapes.ascending(Direction.UP));
        assertThrows(IllegalArgumentException.class, () -> VanillaRailShapes.ascending(Direction.DOWN));
        assertEquals(nw, VanillaRailShapes.curve(Direction.UP, Direction.DOWN));
    }

    @Test
    void onlyProviderProgressCanResumeBlockedFreightCommissioning() {
        assertTrue(RailwayRecoveryPolicy.serviceCanResume(FreightServiceStatus.PLACING));
        assertTrue(RailwayRecoveryPolicy.serviceCanResume(FreightServiceStatus.RUNNING));
        assertTrue(RailwayRecoveryPolicy.serviceCanResume(FreightServiceStatus.PLAYER_MANAGED));
        assertFalse(RailwayRecoveryPolicy.serviceCanResume(FreightServiceStatus.BLOCKED));
        assertFalse(RailwayRecoveryPolicy.serviceCanResume(FreightServiceStatus.UNAVAILABLE));
    }
}
