package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.forestry.HusbandryGround;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.land.SettlementTerritory;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurfaceClimate;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Woodcutters open the land by the farm; the fields follow them. */
class FieldClearingTest {
    private static FrontierWorldState towns(String rules) {
        return NaturalFirstFieldTest.world(new SurfaceClimate("test:plain", 700, 700, true, false), false, FrontierRulesets.installed("frontier-v3-natural-solo-30-" + rules));
    }
    private static SettlementStructure farm(Settlement home) {
        return home.structures().stream().filter(building -> building.kind() == StructureKind.FARM).findFirst().orElseThrow();
    }
    /** The same town, its field land under one roof of leaves. */
    static FrontierBootstrap overgrown(FrontierBootstrap open) {
        var survey = open.terrain().surveyedTerrain().orElseThrow(); var leaves = new HashMap<BlockPosition, NavigationCell>();
        for (var home : open.settlements()) for (var cell : fields(HusbandryGround.of(open), home)) leaves.put(cell.offset(0, 6, 0), new NavigationCell(NavigationShape.FULL, true,
                Optional.of(new NavigationBlockState("minecraft:oak_leaves", Map.of("distance", "2", "persistent", "false", "waterlogged", "false")))));
        return new FrontierBootstrap(open.worldId(), open.seed(), open.bounds(), open.settlements(), open.hive(), open.ruleset(),
                TerrainSurfacePlan.surveyed(survey.prepared(survey.data().worked(leaves, Map.of()))).withPreparation(open.ruleset().genesis().sitePreparation()), open.initialFieldLayouts());
    }
    /** Field columns within the reach of one farm. */
    private static List<BlockPosition> fields(HusbandryGround ground, Settlement home) {
        var at = farm(home).anchor(); var result = new ArrayList<BlockPosition>();
        for (int x = at.x() - 72; x <= at.x() + 72; x++) for (int z = at.z() - 72; z <= at.z() + 72; z++) if (ground.field(x, z)) result.add(new BlockPosition(x, at.y() + 1, z));
        return result;
    }
    @Test void landByTheFarmIsKeptForFieldsOutsideTheTownAndTheGrove() {
        for (var home : towns("r19").bootstrap().settlements()) {
            var ground = HusbandryGround.of(towns("r19").bootstrap()); var fields = fields(ground, home); var town = SettlementTerritory.of(home, 8);
            assertTrue(fields.size() >= home.residents().size() * 27, "room for the founders' bread: " + fields.size());
            assertTrue(fields.stream().noneMatch(cell -> ground.contains(cell.x(), cell.z())));
            assertTrue(fields.stream().anyMatch(cell -> !town.contains(cell.x(), cell.z())));
            var middle = fields.get(fields.size() / 2);
            assertTrue(ground.unplanted(middle), "a tree felled on field land gets no successor");
            assertTrue(ground.unplanted(middle.offset(-3, 0, 3)), "nor does its neighbour whose crown reaches over");
            assertFalse(ground.unplanted(farm(home).anchor().offset(300, 0, 300)), "a wood away from the farm grows again");
        }
        var earlier = towns("r18").bootstrap();
        assertTrue(fields(HusbandryGround.of(earlier), earlier.settlements().getFirst()).isEmpty(), "a running world keeps its rules");
    }
    @Test void treesAreInTheWayOnlyWhereOpenSoilCannotFeedTheFounders() {
        var open = towns("r19").bootstrap(); var home = open.settlements().getFirst(); var land = HusbandryGround.of(open);
        assertTrue(fields(land, home).stream().noneMatch(land::inTheWay), "open land needs no axe");
        var wooded = overgrown(open);
        var wood = HusbandryGround.of(wooded); var town = wooded.settlements().getFirst(); var under = fields(wood, town);
        assertTrue(under.size() >= town.residents().size() * 27, "wooded soil is land for fields");
        assertTrue(under.stream().allMatch(wood::inTheWay));
        assertFalse(wood.inTheWay(farm(town).anchor().offset(300, 1, 300)), "the wood beyond the fields stays");
    }
    @Test void theCrownOfAFelledTreeFreesFieldLandAndNoOther() {
        var state = towns("r19"); var home = state.bootstrap().settlements().getFirst(); var ground = HusbandryGround.of(state.bootstrap());
        var input = new FieldDevelopmentLand.Input(state, state.resourceSites(), state.siteUses(), LandUseExclusions.columns(state));
        var crop = fields(ground, home).getFirst(); var forest = farm(home).anchor().offset(300, 1, 300);
        assertTrue(input.lit(around(crop, false, false), crop));
        assertFalse(input.lit(around(crop, true, true), crop), "a standing tree shades the crop");
        assertTrue(input.lit(around(crop, true, false), crop), "its leaves wither once the trunk is gone");
        assertFalse(input.lit(around(forest, true, false), forest), "elsewhere the next tree grows on the same place");
        assertTrue(new FieldDevelopmentLand.Input(towns("r18"), state.resourceSites(), state.siteUses(), LandUseExclusions.columns(state)).lit(around(crop, true, true), crop), "earlier rules never looked up");
    }
    /** Answers about open sky are kept between surveys, but only while the ground near a cell stays as it was. */
    @Test void aSurveySeesTheWoodThatGrewAndTheWoodThatWent() {
        var state = towns("r19"); var home = state.bootstrap().settlements().getFirst(); var start = farm(home).anchor();
        var id = new io.farfrontier.palemirror.frontier.v3.api.SubjectId("test:fields-by-the-farm");
        var area = new io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Area(id, io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Kind.CULTIVATION,
                new BlockVolume(start.offset(-48, -8, -48), start.offset(48, 8, 48)), Set.of(home.id()));
        var rights = new io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState(0, Map.of(id, area), Map.of());
        var leaves = overgrown(state.bootstrap()).terrain().surveyedTerrain().orElseThrow().data();
        var grown = new HashMap<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region, io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain>();
        leaves.tiles().keySet().forEach(region -> grown.put(region, leaves));
        var trunks = new HashMap<BlockPosition, NavigationCell>();
        for (var cell : fields(HusbandryGround.of(state.bootstrap()), home)) trunks.put(cell.offset(0, 5, 0),
                new NavigationCell(NavigationShape.FULL, true, Optional.of(new NavigationBlockState("minecraft:oak_log", Map.of("axis", "y")))));
        var wood = leaves.worked(trunks, Map.of()); var wooded = new HashMap<>(grown); wooded.replaceAll((region, old) -> wood);
        var open = shaded(state, rights, home, Map.of());
        assertEquals(0, open);
        assertTrue(shaded(state, rights, home, wooded) > 0, "the wood is seen although the open ground was remembered");
        assertEquals(0, shaded(state, rights, home, grown), "leaves without a trunk are remembered apart from the standing wood");
        assertEquals(open, shaded(state, rights, home, Map.of()));
    }
    private static long shaded(FrontierWorldState state, io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState rights, Settlement home,
            Map<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region, io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain> surveys) {
        var checks = FieldDevelopmentLand.survey(new FieldDevelopmentLand.Input(state, state.resourceSites(), rights,
                LandUseExclusions.columns(state), surveys), home.id(), List.of(), 64).searchObservation().checks();
        assertTrue(checks.getOrDefault("SUITABLE", 0L) + checks.getOrDefault("UNDER_TREES", 0L) > 0, "nothing was asked about the sky: " + checks);
        return checks.getOrDefault("UNDER_TREES", 0L);
    }
    private static KnownBlockGeometry<NavigationBlockState> around(BlockPosition crop, boolean leaves, boolean trunk) {
        return at -> Optional.of(new KnownBlockGeometry.Sample<>(leaves && at.equals(crop.offset(0, 5, 0))
                ? new NavigationBlockState("minecraft:oak_leaves", Map.of("distance", "2", "persistent", "false", "waterlogged", "false"))
                : trunk && at.equals(crop.offset(2, 5, 0)) ? new NavigationBlockState("minecraft:oak_log", Map.of("axis", "y"))
                : new NavigationBlockState("minecraft:air", Map.of()), 1, KnownBlockGeometry.Sample.Permission.PUBLIC));
    }
}
