package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ExtractionTerracesTest {
    @Test void aForeignKnownCollisionHaloCannotHideTheExitBeforeAnAccessSupportIsMined() {
        var initial = initial();
        var stone = new BlockExtraction.Block("minecraft:stone", Map.of());
        var air = new BlockExtraction.Block("minecraft:air", Map.of());
        var bridge = SurfaceAnchor.at(0, 63, 0);
        var lower = SurfaceAnchor.at(0, 62, 0);
        var uphill = SurfaceAnchor.at(-1, 64, 0);
        var worker = SurfaceAnchor.at(1, 63, 0);
        var foreign = new BlockPosition(-2, 67, 0);
        var fixed = new LinkedHashMap<BlockPosition, BlockExtraction.Block>();
        for (int x = -3; x <= 3; x++) for (int z = -2; z <= 2; z++) for (int y = 61; y <= 68; y++)
            fixed.put(new BlockPosition(x, y, z), air);
        fixed.remove(bridge.support()); fixed.remove(foreign);
        for (var support : List.of(lower, uphill, worker)) fixed.put(support.support(), stone);
        var definition = initial.bootstrap().ruleset().extraction().definitions().stream()
                .filter(value -> value.before().equals(stone)).findFirst().orElseThrow();
        var cell = new ExtractionLayout.Cell(1, bridge.support(), worker, definition, Set.of());
        var ids = new LinkedHashMap<BlockPosition, Long>();
        fixed.keySet().forEach(position -> ids.put(position, (long) ids.size() + 1));
        var layout = new ExtractionLayout(List.of(cell), fixed, List.of(bridge, lower, uphill, worker), uphill,
                Optional.empty(), uphill, ids, Map.of(), Map.of());
        var site = new ExtractionSite(new SubjectId("site:access-support-halo"),
                initial.bootstrap().settlements().getFirst().id(), layout);
        var deposit = ExtractionDeposit.initial(site, Set.of(1L));
        var deposits = new LinkedHashMap<>(initial.extractionSites().deposits()); deposits.put(site.id(), deposit);
        var sources = initial.extractionSites();
        var extraction = new ExtractionSiteState(
                deposits, sources.work(), sources.nextWorkOrdinal(), sources.geologicalExclusions(), sources.geology(), sources.knowledge())
                .invalidateGeology(foreign);
        var state = initial.withChanges(FrontierWorldStateUpdate.begin().extractionSites(extraction)
                .siteUses(io.farfrontier.palemirror.frontier.v3.model.land.InitialSiteUsePlan.initial(
                        initial.bootstrap(), initial.resourceSites(), extraction)));
        var airState = new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBlockState(air.kind(), air.properties());
        var airFact = io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationObservation.known(
                new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationCell(
                        io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationShape.EMPTY, true, Optional.of(airState)));
        state = new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationGeometryObserved(0,
                Map.of(foreign, airFact), Map.of(airState, airFact)).apply(state,
                io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationGeometryObserved.OWNER);
        var codec = new FrontierWorldStateCodec();
        for (var current : List.of(state, codec.decode(codec.encode(state)))) {
            var local = new ExtractionWorkingSurfaces(current, deposit);
            assertFalse(local.standable(uphill), "the geology-only reader lacks the neighbouring owner's fact");
            var geometry = KnownPedestrianRouteKnowledge.forFrontier(current).forProfile(
                    io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER).geometry();
            assertTrue(geometry.canTraverse(bridge, uphill), "the shared current facts prove the existing exit");
            assertFalse(ExtractionWorkSafety.available(current, deposit, cell),
                    "removing this bridge would make that known exit a two-block rise");
        }
    }

    @Test void exposedResourceTopIsPublicGroundWithoutAWorkstationAndDisappearsOnDepletion() {
        var initial = initial(); var original = deposit(initial); var layout = original.site().layout();
        var cell = layout.cells().stream().filter(value -> value.source().y() == value.workstation().y() + 1)
                .filter(value -> !layout.accessSurfaces().contains(new SurfaceAnchor(value.source())))
                .min(Comparator.comparingLong(ExtractionLayout.Cell::id)).orElseThrow();
        var partial = new ExtractionDeposit(original.site(), original.cells(), original.geometry(),
                new WorkAreaDevelopment(original.development().revision() + 1, original.cells().keySet()));
        for (var other : layout.cells()) if (other.id() != cell.id()
                && partial.cells().get(other.id()).disposition() == ExtractionDeposit.Disposition.PRESENT)
            partial = partial.extracted(other.id(), partial.cells().get(other.id()).revision(), "fixture:exposed-" + other.id());
        var state = initial.withChanges(FrontierWorldStateUpdate.begin().extractionSites(initial.extractionSites().replace(partial)));
        var origin = new SurfaceAnchor(cell.source());
        var knowledge = KnownPedestrianRouteKnowledge.forFrontier(state);
        assertTrue(knowledge.geometry().knowsSupport(origin), "known solid resource top is not limited to work stations");
        assertFalse(knowledge.geometry().blocked(origin));
        assertTrue(new ExtractionAvailableFront(state, partial).stations().contains(origin),
                "an exposed top is also a mining front, even before the planned lower floor is clear");
        assertTrue(knowledge.geometry().blocked(new SurfaceAnchor(cell.source().offset(0, -1, 0))),
                "a walkable top remains a solid obstacle to a body on a lower level");
        assertEquals(layout.storagePort(), knowledge.plannedBetween(origin, layout.storagePort()).getLast());
        var codec = new FrontierWorldStateCodec();
        var restored = codec.decode(codec.encode(state));
        assertTrue(new ExtractionAvailableFront(restored, restored.extractionSites().deposits().get(partial.site().id()))
                .stations().contains(origin), "recovery uses the same current contact for mining and navigation");
        assertEquals(layout.storagePort(), KnownPedestrianRouteKnowledge.forFrontier(codec.decode(codec.encode(state)))
                .plannedBetween(origin, layout.storagePort()).getLast(), "recovery derives the same contacts without actor exceptions");
        var depleted = state.withChanges(FrontierWorldStateUpdate.begin().extractionSites(state.extractionSites().replace(
                partial.extracted(cell.id(), partial.cells().get(cell.id()).revision(), "fixture:last-source"))));
        assertFalse(KnownPedestrianRouteKnowledge.forFrontier(depleted).geometry().knowsSupport(origin));
        assertFalse(new ExtractionAvailableFront(depleted, depleted.extractionSites().deposits().get(partial.site().id()))
                .stations().contains(origin), "depletion withdraws the mining stance as well as the navigation contact");
        assertTrue(KnownPedestrianRouteKnowledge.forFrontier(depleted).geometry().supportExcluded(origin));
    }
    private static FrontierWorldState initial() {
        return FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:terraced-quarry"),
                20260918065L, FrontierRulesets.installed("frontier-v3-quarry-graybox-r6")));
    }
    private static ExtractionDeposit deposit(FrontierWorldState state) {
        return state.extractionSites().deposits().values().stream().min(Comparator.comparing(value -> value.site().id())).orElseThrow();
    }
    /** Geometry history fixture only; does not issue output or stand in for actual mining. */
    private static FrontierWorldState clearDeclared(FrontierWorldState state) {
        var prior = deposit(state);
        var next = new ExtractionDeposit(prior.site(), prior.cells(), prior.geometry(),
                new WorkAreaDevelopment(prior.development().revision() + 1, prior.cells().keySet()));
        for (long id : next.cells().keySet()) if (next.cells().get(id).disposition() == ExtractionDeposit.Disposition.PRESENT)
            next = next.extracted(id, next.cells().get(id).revision(), "fixture:prior-clearance-" + id);
        return state.withChanges(FrontierWorldStateUpdate.begin().extractionSites(state.extractionSites().replace(next)));
    }
    @Test void availableFrontChecksInteractionBeforeQuotaAndRetainsExitWhenLoweringNaturalLand() {
        var sample = new io.farfrontier.palemirror.frontier.v3.model.geometry.KnownBlockGeometry.Sample<>("stone", 1,
                io.farfrontier.palemirror.frontier.v3.model.geometry.KnownBlockGeometry.Sample.Permission.PUBLIC);
        var station = SurfaceAnchor.at(0, 60, 0);
        var selected = io.farfrontier.palemirror.frontier.v3.model.geometry.AdjacentExcavationPlanner.propose(List.of(station),
                point -> Optional.of(sample), ignored -> true, ignored -> true, "stone"::equals, "stone"::equals, 1,
                io.farfrontier.palemirror.frontier.v3.model.geometry.AdjacentExcavationPlanner.adjacentSelection(),
                column -> column.floor().x() == 1);
        assertEquals(1, selected.size()); assertEquals(1, selected.getFirst().floor().x());
        var lower = SurfaceAnchor.at(1, 59, 0);
        var current = Map.of(new TerrainColumn(1, 0), SurfaceAnchor.at(1, 60, 0), new TerrainColumn(0, 0), station);
        assertTrue(io.farfrontier.palemirror.frontier.v3.model.geometry.WorkingSurfaceTransition.preservesAccess(lower, current,
                ignored -> true, Set.of()));
        assertFalse(io.farfrontier.palemirror.frontier.v3.model.geometry.WorkingSurfaceTransition.preservesAccess(lower, current,
                ignored -> true, Set.of(SurfaceAnchor.at(1, 60, 0).support())));
        assertFalse(io.farfrontier.palemirror.frontier.v3.model.geometry.WorkingSurfaceTransition.preservesAccess(lower,
                Map.of(new TerrainColumn(1, 0), SurfaceAnchor.at(1, 60, 0), new TerrainColumn(0, 0), SurfaceAnchor.at(0, 61, 0)),
                ignored -> true, Set.of()), "lowering may not turn an existing exit into a two-block wall");
    }
    @Test void grayboxRisesUseTheSameNaturalDeclarationsForColdKnowledgeAndPhysicalProjection() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:available-front-rises"),
                20260918065L, FrontierRulesets.installed("frontier-v3-quarry-graybox-r7")));
        int rises = 0;
        for (var quarry : state.extractionSites().deposits().values()) {
            var above = quarry.site().layout().terrainSupports().keySet().stream().filter(point -> point.y() > 63).findFirst();
            if (above.isEmpty()) continue;
            rises++;
            var point = above.orElseThrow();
            var fact = ExtractionGroundKnowledge.forSite(state, quarry).at(point).orElseThrow();
            var physical = ExtractionWorksiteBlocks.declared(quarry).stream().filter(cell -> cell.position().equals(point)).findFirst().orElseThrow();
            assertEquals(WorksiteBlock.Role.NATURAL_TERRAIN, physical.key().role());
            assertEquals(fact.block(), physical.block()); assertEquals("minecraft:stone", physical.block().kind());
            assertTrue(KnownPedestrianRouteKnowledge.forFrontier(state).geometry().blocked(SurfaceAnchor.at(point.x(), 63, point.z())));
            assertFalse(quarry.site().layout().fixedBlocks().containsKey(point));
        }
        assertEquals(3, rises);
        var codec = new FrontierWorldStateCodec(); assertEquals(state, codec.decode(codec.encode(state)));
    }
    @Test void registryRejectsForeignOutputBeforeAnExtractionCanRun() {
        var state = initial(); var deposits = state.extractionSites().deposits(); var quarry = deposit(state);
        var id = new SubjectId("work:registry-output-check");
        var execution = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId(
                new SubjectId("resident:registry-output-check"),
                io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.EXTRACTION, id, 1);
        var source = quarry.available(Set.of()).getFirst();
        var valid = new ExtractionWork(id, quarry.site().id(), execution, new SubjectId("tool:registry-output-check"),
                new InventoryCustody.ContainerSlot(QuarryStorageFixture.container(state, quarry.site()), 0),
                state.inventory().containers().get(QuarryStorageFixture.container(state, quarry.site())).storage().orElseThrow().endpoint(),
                state.inventory().containers().get(QuarryStorageFixture.container(state, quarry.site())).storage().orElseThrow().endpoint(), "minecraft:cobblestone",
                new SubjectId("custody:registry-output-check"), new SubjectId("lot:registry-output-check"),
                0, ExtractionWork.Phase.TAKE_TOOL, 1, Optional.of(ExtractionWorkEffects.target(quarry, source)),
                Optional.empty(), Optional.empty());
        assertDoesNotThrow(() -> new ExtractionSiteState(deposits, Map.of(id, valid), 1));
        var wrong = new ExtractionWork(valid.id(), valid.siteId(), valid.execution(), valid.toolId(), valid.toolReturnSlot(),
                valid.toolSource(), valid.storageTarget(), "minecraft:dirt", valid.carriedAccountId(), valid.outputLotId(), valid.batch(), valid.phase(), valid.revision(),
                valid.target(), valid.labour(), valid.pending());
        assertThrows(IllegalArgumentException.class, () -> new ExtractionSiteState(deposits, Map.of(id, wrong), 1));
    }
}
