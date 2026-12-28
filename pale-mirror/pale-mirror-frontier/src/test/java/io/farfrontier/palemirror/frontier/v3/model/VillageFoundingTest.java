package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSitePlan;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.land.SettlementTerritory;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.worldgen.*;
import java.util.*;
import java.util.function.IntBinaryOperator;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** A village is founded on land that is not level: a long slope with mounds on it. */
class VillageFoundingTest {
    private static final FrontierRuleset RULES = FrontierRulesets.installed("frontier-v3-natural-solo-30-r18");
    private static final WorldId WORLD = new WorldId("frontier:village-test");
    private static NavigationCell cell(String kind, NavigationShape shape) {
        return new NavigationCell(shape, true, Optional.of(new NavigationBlockState(kind, Map.of())));
    }
    private static TerrainSurfacePlan land(IntBinaryOperator height) {
        var centre = RULES.worldLayout().settlements().getFirst(); var tiles = new HashMap<Region, SurveyedTerrain.Tile>();
        var bounds = RULES.worldLayout().bounds();
        for (int cx = Math.max(bounds.minX() >> 4, (centre.x() >> 4) - 16); cx <= Math.min((bounds.maxXExclusive() >> 4) - 1, (centre.x() >> 4) + 16); cx++)
            for (int cz = Math.max(bounds.minZ() >> 4, (centre.z() >> 4) - 16); cz <= Math.min((bounds.maxZExclusive() >> 4) - 1, (centre.z() >> 4) + 16); cz++) {
                int[] starts = new int[257]; short[] ends = new short[768], cells = new short[768], ground = new short[256];
                for (int c = 0; c < 256; c++) {
                    int y = height.applyAsInt(cx * 16 + c / 16 - centre.x(), cz * 16 + c % 16 - centre.z());
                    starts[c] = c * 3; ends[c * 3] = (short) y; ends[c * 3 + 1] = (short) (y + 1); ends[c * 3 + 2] = 320;
                    cells[c * 3 + 1] = 1; cells[c * 3 + 2] = 2; ground[c] = (short) y;
                }
                starts[256] = 768;
                tiles.put(new Region(cx, cz), new SurveyedTerrain.Tile(-64, 320, starts, ends, cells, ground));
            }
        var data = new SurveyedTerrain(-64, 320, List.of(cell("minecraft:dirt", NavigationShape.FULL), cell("minecraft:grass_block", NavigationShape.FULL),
                cell("minecraft:air", NavigationShape.EMPTY)), tiles);
        return TerrainSurfacePlan.surveyed(new WorldTerrainSurvey(WorldTerrainSurvey.Producer.NATIVE_GENERATOR, WORLD, 140L, "a".repeat(64), data));
    }
    private static int mounds(int x, int z) { return 80 + Math.floorDiv(x + 40, 14) + (Math.floorMod(x, 23) < 6 && Math.floorMod(z, 19) < 6 ? 2 : 0); }

    @Test void aSlopeWithMoundsBecomesOneWalkableVillage() {
        var native_ = land(VillageFoundingTest::mounds);
        var world = FrontierBootstrapper.create(WORLD, 140L, RULES, native_); var town = world.settlements().getFirst(); var terrain = world.terrain();
        assertEquals("village", town.layout().scheme());
        var paving = new HashMap<TerrainColumn, Integer>();
        for (var at : town.layout().paving()) {
            paving.put(new TerrainColumn(at.x(), at.z()), at.y());
            // Doorsteps inside a yard follow the floor of their building; the street itself is the ground.
            if (town.layout().plots().values().stream().noneMatch(plot -> at.x() >= plot.bounds().min().x() && at.x() < plot.bounds().max().x()
                    && at.z() >= plot.bounds().min().z() && at.z() < plot.bounds().max().z())) assertEquals(terrain.supportYAt(at.x(), at.z()), at.y(), at.toString());
        }
        // Every street cell is reached from every other by steps of at most one block.
        var seen = new HashSet<TerrainColumn>(); var queue = new ArrayDeque<TerrainColumn>(); var first = paving.keySet().iterator().next(); seen.add(first); queue.add(first);
        while (!queue.isEmpty()) {
            var at = queue.remove();
            for (var way : FacilityFacing.values()) {
                var next = new TerrainColumn(at.x() + way.x(), at.z() + way.z());
                if (paving.containsKey(next) && Math.abs(paving.get(next) - paving.get(at)) <= 1 && seen.add(next)) queue.add(next);
            }
        }
        assertEquals(paving.size(), seen.size());
        for (var building : town.structures()) {
            var bounds = building.placement().volume(building.definition().parcel()); int ground = BuildingSitePlan.compile(terrain, building).groundY();
            for (int x = bounds.min().x(); x < bounds.max().x(); x++) for (int z = bounds.min().z(); z < bounds.max().z(); z++)
                assertEquals(ground, terrain.supportYAt(x, z), () -> "yard of " + building.id() + " is not level");
        }
        var farm = town.structures().stream().filter(building -> building.kind() == StructureKind.FARM).findFirst().orElseThrow();
        assertFalse(SettlementTerritory.of(town, RULES.labour().commonWork().orElseThrow().townMargin()).contains(farm.anchor().x(), farm.anchor().z()));
        var works = terrain.surveyedTerrain().orElseThrow().data().worksSince(native_.surveyedTerrain().orElseThrow().data());
        assertFalse(works.isEmpty());
        assertTrue(works.keySet().stream().allMatch(at -> Math.abs(at.y() - native_.supportYAt(at.x(), at.z())) <= VillageGround.DEEPEST + 1));
        assertEquals(world, FrontierBootstrapper.create(WORLD, 140L, RULES, land(VillageFoundingTest::mounds)), "the same land gives the same village");
    }
    @Test void aCliffAcrossTheLandIsRefusedInsteadOfDugThrough() {
        assertThrows(IllegalArgumentException.class, () -> FrontierBootstrapper.create(WORLD, 140L, RULES, land((x, z) -> Math.floorMod(x + z, 40) < 20 ? 70 : 110)));
    }
}
