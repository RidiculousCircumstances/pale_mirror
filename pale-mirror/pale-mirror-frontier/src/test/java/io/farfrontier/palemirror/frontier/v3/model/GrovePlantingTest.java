package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockVolume;
import io.farfrontier.palemirror.frontier.v3.model.land.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ForestryOwnerCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GrovePlantingTest {
    private static final BlockExtraction.Block LOG = new BlockExtraction.Block("minecraft:oak_log", Map.of("axis", "y"));

    @Test void aGroveStandsOutsideEveryTownAndFieldsLeaveItAlone() {
        var state = NaturalFirstFieldTest.orderedTowns(); var world = state.bootstrap(); var ground = HusbandryGround.of(world);
        var towns = world.settlements().stream().map(home -> SettlementTerritory.of(home, 8)).toList();
        for (var home : world.settlements()) {
            var plots = ground.plots(home.id()); assertEquals(12, plots.size());
            for (var plot : plots) {
                assertEquals(4, Set.copyOf(plot.places()).size());
                for (var place : plot.places()) {
                    assertTrue(ground.contains(place.x(), place.z())); assertFalse(ground.town(place));
                    assertTrue(towns.stream().noneMatch(town -> town.contains(place.x(), place.z())));
                    assertTrue(Math.abs(place.x() - plot.station().x()) <= 4 && Math.abs(place.z() - plot.station().z()) <= 4, "one stand reaches every place");
                }
            }
            int minX = plots.stream().mapToInt(plot -> plot.station().x()).min().orElseThrow(), maxX = plots.stream().mapToInt(plot -> plot.station().x()).max().orElseThrow();
            assertTrue(maxX - minX <= 64, "a grove is one place");
            assertTrue(ground.town(home.anchor()));
            var input = new FieldDevelopmentLand.Input(state, state.resourceSites(), state.siteUses(), LandUseExclusions.columns(state));
            var fields = FieldDevelopmentLand.survey(input, home.id(), List.of(), 64).cells();
            assertEquals(64, fields.size());
            assertTrue(fields.stream().noneMatch(cell -> ground.contains(cell.support().x(), cell.support().z())));
        }
        assertTrue(FrontierRulesets.installed("frontier-v3-natural-solo-30-r14").forestry().replanting().isEmpty());
    }

    @Test void saplingsBroughtHomeFillThePlotsPlaceByPlace() {
        var world = NaturalFirstFieldTest.orderedTowns().bootstrap(); var home = world.settlements().getFirst().id();
        var rules = world.ruleset().forestry(); var replanting = rules.replanting().orElseThrow();
        var plots = HusbandryGround.of(world).plots(home); var first = plots.getFirst();
        var area = new SiteUseState.Area(new SubjectId("area:wood"), SiteUseState.Kind.FORESTRY, new BlockVolume(first.station().support().offset(-1_000, -100, -1_000), first.station().support().offset(1_000, 200, 1_000)), Set.of(home));
        var rights = new SiteUseState(0, Map.of(area.id(), area), Map.of()); var operation = new SiteUseState.Operation(area.kind(), area.id());
        var grant = new SiteUseState.Grant(area.id(), area.kind(), home, 1);
        var owner = new CanonicalOwnerId(world.worldId(), CanonicalOwnerId.Kind.FORESTRY, home);
        assertTrue(GrovePlanting.opening(world, ForestryOwnerState.fresh(owner), rights).isEmpty(), "no saplings, no grove");

        // Trees felled in the wood until their crowns gave enough for the first plot.
        var sources = new HashMap<TreeId, ForestryOwnerState.Source>(); int held = 0;
        for (int i = 0; held < 4; i++) {
            var origin = first.station().support().offset(8 * i - 900, 1, 900);
            var tree = ForestTree.initial(new TreeDescriptor(new TreeId(new UUID(9, i)), 1, "minecraft:tree_feature", "minecraft:oak", origin,
                    TreeBlocks.capture(origin, Map.of(origin, LOG, origin.offset(0, 1, 0), LOG, origin.offset(0, 2, 0), LOG, origin.offset(0, 3, 0), LOG))));
            for (int log = 0; log < 4; log++) tree = tree.extract(log, "work/" + log);
            sources.put(tree.declaration().id(), new ForestryOwnerState.Source(tree, operation, area, grant, Optional.empty()));
            held += replanting.saplings(tree.declaration());
        }
        var state = new ForestryOwnerState(owner, 1, sources, Optional.empty(), 0, 0, Map.of());
        assertEquals(Map.of("minecraft:oak", held), GrovePlanting.saplings(replanting, state));
        assertTrue(GrovePlanting.next(world, state, first.station(), Set.of(), 0).isEmpty());

        int opened = 0;
        for (var place = GrovePlanting.opening(world, state, rights); place.isPresent(); place = GrovePlanting.opening(world, state, rights)) {
            assertEquals(first.places().size() > opened ? first.places().get(opened) : plots.get(1).places().get(opened - 4), place.orElseThrow().tree().origin());
            state = through(state, new ForestryOwnerState.Offered(state.revision(), place.orElseThrow(), 10));
            state = through(state, new ForestryOwnerState.LandAnswered(place.orElseThrow(), Optional.of(grant), 10));
            var source = state.sources().get(place.orElseThrow().tree().id());
            assertEquals(0, source.tree().remaining()); assertTrue(source.ripeAt().isEmpty());
            var air = new HashMap<Integer, BlockExtraction.Block>();
            for (int log = 0; log < source.tree().declaration().logs().size(); log++) air.put(log, ForestrySurface.AIR);
            state = through(state, new ForestryOwnerState.SourceCaptured(source, air, Set.of()));
            opened++;
        }
        assertEquals(held, opened, "never more places than saplings");
        assertTrue(state.regrowth(1_000_000).isEmpty(), "an empty place grows nothing");
        var planting = GrovePlanting.next(world, state, first.station(), Set.of(), 100).orElseThrow();
        assertEquals(4, planting.trees().size()); assertEquals(first.station(), planting.station());
        assertTrue(planting.current(state)); assertEquals(replanting.growthTicks(), planting.growthTicks());
        for (var id : planting.trees()) assertTrue(state.sources().get(id).tree().declaration().logs().size() >= 4);
    }
    @Test void aStumpBetweenTheHousesIsNotReplanted() {
        var world = NaturalFirstFieldTest.orderedTowns().bootstrap(); var ground = HusbandryGround.of(world);
        var town = SettlementTerritory.of(world.settlements().getFirst(), 8);
        assertTrue(ground.town(new BlockPosition(town.minX(), 64, town.minZ()))); assertFalse(ground.town(new BlockPosition(town.minX() - 1, 64, town.minZ())));
        assertFalse(HusbandryGround.none().town(world.settlements().getFirst().anchor()));
    }
    private static ForestryOwnerState through(ForestryOwnerState state, ForestryOwnerState.Change change) {
        var next = ForestryOwnerCodec.event(ForestryOwnerCodec.event(change)).apply(state);
        assertEquals(next, ForestryOwnerCodec.snapshot(ForestryOwnerCodec.snapshot(next)));
        return next;
    }
}
