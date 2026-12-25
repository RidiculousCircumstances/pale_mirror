package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ownership.SettlementManufacturing;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import io.farfrontier.palemirror.frontier.v3.worldgen.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import static org.junit.jupiter.api.Assertions.*;

/** Real source cursor and controlled route-result port. Preview is advice;
 * neither this test nor the cursor offers land or creates extracted stock. */
@Timeout(30)
class FrontierV3MiningRecoveryTest {
    @Test void aRevokedCanonicalChoiceCanDiscoverItsReplacementDespiteItsUncoveredDemand() {
        var world = world(); var boot = world.bootstrap(); var home = boot.settlements().getFirst().id();
        var extraction = new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.EXTRACTION, home);
        var mines = ExtractionOwnerState.fresh(extraction);
        var owner = new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, home);
        var old = new SettlementProductionPlan(owner, 1, Set.of(), Set.of("minecraft:coal"), List.of(), Map.of("minecraft:coal", 1L),
                List.of(new ProductionChainAllocation.PlannedProcess("mining-opportunity:revoked", "minecraft:coal", 1, Map.of(), Map.of())),
                new SupplyPlanner.Plan(Map.of()), Map.of(), List.of());
        var economy = new SettlementEconomyState(owner, 1, ResidentWorkPermissions.none(), 0, 0, Optional.empty(), Optional.empty(), Optional.of(old), 1);
        var stock = OwnedStockFixtures.fresh(new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, home), FungibleResourceLedger.empty(),
                Map.of(extraction, Set.of(io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.EXTRACTION)));
        var person = HumanPopulation.initialProfile(boot, boot.settlements().getFirst().residents().getFirst(), 0);
        var activity = SettlementActivityState.fresh(new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, home), List.of(person.id()), boot.ruleset().residentLife());
        var input = new SettlementManufacturing.Input(boot, home, stock, List.of(), List.of(), activity, List.of(), List.of(person),
                ClinicalOwnerState.fresh(new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.CLINICAL, home), List.of(person.id())), economy,
                GuardRecruitmentState.fresh(new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, home), boot.ruleset()),
                Optional.empty(), Optional.empty(), Optional.of(mines), 1, Map.of());
        var cursor = new FrontierV3OwnedMining.Preparation(new FrontierV3OwnedMining.Input(world, mines, world.siteUses(), Map.of(),
                input, OwnedProductionDemand.FuelProspect.NONE, Optional.of("minecraft:coal")));
        Optional<Optional<ExtractionOwnerState.Pending>> result = Optional.empty();
        var routes = new PedestrianRoutePlanner() {
            public PedestrianRouteResult query(PedestrianRouteGeometry geometry, SurfaceAnchor from, SurfaceAnchor to) { return found(from, to); }
            public PedestrianRouteResult query(PedestrianRouteRequest request, PedestrianPlanningService service) {
                return found(request.start(), request.targets().getFirst());
            }
        };
        for (int n = 0; n < 10_000 && result.isEmpty(); n++)
            result = PedestrianRoutePlanning.prepare(routes, cursor::advance).observation().result();
        assertTrue(cursor.preview, "the revoked choice must not be admitted directly");
        assertTrue(cursor.acceptedOpportunity.isEmpty());
        assertTrue(result.orElseThrow().isPresent(), () -> "replacement discovery failed: " + cursor.selection.progress());
        var proposal = result.orElseThrow().orElseThrow();
        var replacement = new MiningSourceOpportunity("minecraft:coal", cursor.selection.selectedTarget(), cursor.selection.selectedOpening(),
                proposal, mines.sourceDeclarations(), 1000);
        var reviews = new FrontierV3MiningOpportunities();
        reviews.publish(replacement.product(), mines, world.siteUses(), Map.of(), Map.of(), cursor.selection.selectedSurveyReads(), 1000, Optional.of(replacement));
        assertEquals(List.of(replacement), reviews.read(mines, world.siteUses(), Map.of(), Map.of(), 2));
        assertFalse(replacement.selectedBy(old.chain(), mines, world.siteUses(), List.of(), 2), "replacement still requires a new economic selection");
        assertTrue(mines.pending().isEmpty()); assertTrue(mines.sources().isEmpty()); assertTrue(mines.jobs().isEmpty());
        assertEquals(0, stock.resources().totalQuantity(home, "minecraft:coal"));
    }
    private static PedestrianRouteResult found(SurfaceAnchor from, SurfaceAnchor to) {
        var route = new ArrayList<SurfaceAnchor>(); route.add(from); var point = from;
        while (!point.equals(to)) {
            int x = Integer.compare(to.x(), point.x()), z = x == 0 ? Integer.compare(to.z(), point.z()) : 0;
            if (x == 0 && z == 0) x = 1;
            point = new SurfaceAnchor(point.support().offset(x, Integer.compare(to.y(), point.y()), z)); route.add(point);
        }
        return new PedestrianRouteResult(PedestrianRouteResult.Status.FOUND, route, 1, 1, "test:route-result-port");
    }
    private static FrontierWorldState world() {
        var rules = FrontierRulesets.installed("frontier-v3-natural-resources-r41"); var id = new WorldId("test:mining-recovery");
        var areas = NaturalPreparationAreas.compile(rules.worldLayout().bounds(), rules.worldLayout().settlements(), rules.genesis().hiveAnchors(), rules.genesis().natural().orElseThrow());
        int[] starts = new int[257]; short[] ends = new short[768], cells = new short[768], ground = new short[256], climates = new short[256];
        for (int c = 0; c < 256; c++) { int i = c * 3; starts[c] = i; ends[i] = 63; ends[i + 1] = 64; cells[i + 1] = 1; ends[i + 2] = 320; cells[i + 2] = 2; ground[c] = 63; } starts[256] = 768;
        var tile = new SurveyedTerrain.Tile(55, 320, starts, ends, cells, ground, climates);
        var tiles = new HashMap<Region, SurveyedTerrain.Tile>(); areas.forEach(area -> tiles.put(area, tile));
        var palette = List.of(new NavigationCell(NavigationShape.FULL, true, Optional.of(new NavigationBlockState("minecraft:coal_ore", Map.of()))),
                new NavigationCell(NavigationShape.FULL, true, Optional.of(new NavigationBlockState("minecraft:grass_block", Map.of("snowy", "false")))),
                new NavigationCell(NavigationShape.EMPTY, true, Optional.of(new NavigationBlockState("minecraft:air", Map.of()))));
        var survey = new WorldTerrainSurvey(WorldTerrainSurvey.Producer.NATIVE_GENERATOR, id, 140, "a".repeat(64),
                new SurveyedTerrain(-64, 320, palette, List.of(new SurfaceClimate("test:plain", 700, 700, true, false)), tiles));
        return FrontierWorldState.initial(FrontierBootstrapper.create(id, 140, rules, TerrainSurfacePlan.surveyed(survey)));
    }
}
