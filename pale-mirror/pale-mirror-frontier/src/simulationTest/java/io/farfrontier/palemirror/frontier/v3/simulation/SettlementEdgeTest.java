package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.model.FrontierRulesets;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationGeometryState;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SettlementEdgeTest {
    @Test void theGroundBesideTheMapIsKnownAndHoldsNoFooting() {
        var world = AuthoredTerrain.plain(FrontierRulesets.installed("frontier-v3-natural-twelve-r43"), false);
        var terrain = world.terrain().surveyedTerrain().orElseThrow().data();
        var ground = SettlementFoundation.closed(world, NavigationGeometryState.empty());
        assertFalse(ground.surveys().isEmpty());
        assertTrue(ground.surveys().keySet().stream().noneMatch(terrain.tiles()::containsKey), "surveyed ground stays as it was");
        for (var region : ground.surveys().keySet()) {
            var beside = ground.surveys().get(region);
            for (int x = region.x() << 4; x < (region.x() << 4) + 16; x++) for (int z = region.z() << 4; z < (region.z() << 4) + 16; z++) {
                assertTrue(beside.supportColumnKnown(x, z));
                assertTrue(beside.groundAt(x, z).isEmpty());
            }
        }
        for (var tile : terrain.tiles().keySet()) for (int[] step : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            var next = new io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region(tile.x() + step[0], tile.z() + step[1]);
            assertTrue(terrain.tiles().containsKey(next) || ground.surveys().containsKey(next));
        }
    }
}
