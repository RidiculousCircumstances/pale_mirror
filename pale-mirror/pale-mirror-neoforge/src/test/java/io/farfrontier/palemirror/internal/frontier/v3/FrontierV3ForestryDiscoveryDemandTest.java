package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.forestry.TimberDiscovery;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockVolume;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3ForestryDiscoveryDemandTest {
    private static final FrontierRuleset RULES = FrontierRulesets.installed("frontier-v3-natural-twelve-r43");
    private static final CanonicalOwnerId OWNER = new CanonicalOwnerId(new WorldId("test:timber-discovery"),
            CanonicalOwnerId.Kind.FORESTRY, new SubjectId("settlement:1"));

    @Test void equalCostTimberUsesTreeIdentityAndUnwitnessedSourcesRequireHotAdmission() {
        var sources = new HashMap<TreeId, ForestryOwnerState.Source>(); add(sources, "oak", 2); add(sources, "oak", 2);
        var ordered = sources.values().stream().sorted(Comparator.comparing(source -> source.tree().declaration().id())).toList();
        var tool = new ExactItemStack(new SubjectId("item:ranking-axe"), OWNER.subject(), "minecraft:iron_axe", 1,
                new InventoryCustody.ContainerSlot(new SubjectId("container:tools"), 0), new ItemCondition(250, 0));
        var stock = ResourceStockState.fresh(new CanonicalOwnerId(OWNER.world(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, OWNER.subject()),
                FungibleResourceLedger.empty(), Map.of(OWNER, Set.of(io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.FORESTRY)),
                ResourceStockSources.fresh(List.of()));
        var economy = new CanonicalOwnerId(OWNER.world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, OWNER.subject());
        var plan = new SettlementProductionPlan(economy, 1, Set.of(), Set.of("minecraft:oak_log"), List.of(),
                Map.of("minecraft:oak_log", 4L), List.of(), new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan(Map.of()),
                Map.of(), List.of());
        stock = stock.apply(new ResourceAllocationChanged(stock.owner(),
                new OwnerOperationId(economy, OwnerOperationId.Kind.RESOURCE_ALLOCATE, 1), plan));
        var origin = SurfaceAnchor.at(6, 65, 0);
        assertEquals(ordered, io.farfrontier.palemirror.frontier.v3.model.forestry.TimberRanking.rankTrees(RULES, List.of(ordered.get(1), ordered.get(0)),
                tool, true, origin, OWNER.subject(), stock, List.of(), Set.of("minecraft:oak_log")), "equal travel and yield use ascending TreeId");
        var storeId = new SubjectId("container:unavailable-timber-store");
        var station = SurfaceAnchor.at(8, 65, 0);
        var endpoint = new ShipmentEndpoint.Storage(OWNER.subject(), storeId, station, Optional.empty(), station);
        var store = ContainerRecord.storage(storeId, OWNER.subject(), 27, StorageBlockKind.CHEST,
                new ResourceStoragePolicy(endpoint, ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE));
        assertEquals(ordered, io.farfrontier.palemirror.frontier.v3.model.forestry.TimberRanking.rankTrees(RULES, ordered, tool, true, origin, OWNER.subject(), stock, List.of(store), Set.of("minecraft:oak_log")),
                "a store without available stock-source authority must not change candidate travel costs");
        assertTrue(io.farfrontier.palemirror.frontier.v3.model.forestry.TimberRanking.rankTrees(RULES, ordered, tool, false, origin, OWNER.subject(), stock, List.of(), Set.of("minecraft:oak_log")).isEmpty());
        var first = ordered.getFirst(); var tree = first.tree();
        var saved = new HashMap<Integer, BlockExtraction.Block>();
        for (int i = 0; i < tree.declaration().logs().size(); i++) saved.put(i, tree.declaration().logs().block(i));
        var cold = first.changed(tree, new ForestrySurface(tree.reference(), 1, saved, Set.of(), true));
        assertTrue(io.farfrontier.palemirror.frontier.v3.model.forestry.TimberRanking.sourceUsable(cold, false));
        assertTrue(io.farfrontier.palemirror.frontier.v3.model.forestry.TimberRanking.sourceUsable(cold, true));
        var unwitnessedCold = first.changed(tree, new ForestrySurface(tree.reference(), 1, Map.of(), Set.of(), true));
        assertFalse(io.farfrontier.palemirror.frontier.v3.model.forestry.TimberRanking.sourceUsable(unwitnessedCold, false));
        assertFalse(io.farfrontier.palemirror.frontier.v3.model.forestry.TimberRanking.sourceUsable(unwitnessedCold, true));
        var loading = first.changed(tree, new ForestrySurface(tree.reference(), 1, Map.of(), tree.declaration().footprint(), false));
        assertFalse(io.farfrontier.palemirror.frontier.v3.model.forestry.TimberRanking.sourceUsable(loading, true));
    }

    @Test void unrequestedTimberIsNotAnExecutableSourceEvenWithAUsableTreeAndAxe() {
        var sources = new HashMap<TreeId, ForestryOwnerState.Source>(); add(sources, "oak", 2);
        var tool = new ExactItemStack(new SubjectId("item:axe"), OWNER.subject(), "minecraft:iron_axe", 1,
                new InventoryCustody.ContainerSlot(new SubjectId("container:tools"), 0), new ItemCondition(250, 0));
        assertTrue(TreeFelling.affordableLogs(sources.values().iterator().next().tree(), tool, RULES) > 0);
        var stock = ResourceStockState.fresh(new CanonicalOwnerId(OWNER.world(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, OWNER.subject()),
                FungibleResourceLedger.empty(), Map.of(OWNER, Set.of(io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.FORESTRY)), ResourceStockSources.fresh(List.of()));
        assertTrue(io.farfrontier.palemirror.frontier.v3.model.forestry.TimberRanking.rankTrees(RULES, List.copyOf(sources.values()), tool, true,
                SurfaceAnchor.at(0, 64, 0), OWNER.subject(), stock, List.of(), Set.of()).isEmpty(),
                "no accepted timber scope means no source to admit");
    }

    @Test void anAdmittedTimberVisitDoesNotDependOnAnImmediateRawShortfall() {
        var sources = new HashMap<TreeId, ForestryOwnerState.Source>();
        add(sources, "oak", 2);
        var forest = forest(sources);
        var source = sources.values().iterator().next();
        var tool = new ExactItemStack(new SubjectId("item:accepted-axe"), OWNER.subject(), "minecraft:iron_axe", 1,
                new InventoryCustody.ContainerSlot(new SubjectId("container:tools"), 0), new ItemCondition(250, 0));
        var stock = ResourceStockState.fresh(new CanonicalOwnerId(OWNER.world(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, OWNER.subject()),
                FungibleResourceLedger.empty(), Map.of(OWNER, Set.of(io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.FORESTRY)),
                ResourceStockSources.fresh(List.of()));
        var witness = new TimberProductionWitness(OWNER, "test:accepted-oak", "minecraft:oak_log", 0,
                new SubjectId("resident:1-1"), tool.id(), "minecraft:oak_log", 1000,
                List.of(new TimberProductionWitness.Visit(source.tree().reference(), 0, 2, 200, 500)));
        var request = SourceProductionRequest.selected(witness, 1);
        var economy = new CanonicalOwnerId(OWNER.world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, OWNER.subject());
        var plan = new SettlementProductionPlan(economy, 1, Set.of(), Set.of("minecraft:oak_log"), List.of(),
                Map.of(), List.of(), new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan(Map.of()),
                Map.of(), List.of(), List.of(), List.of(), List.of(request));
        var admitted = stock.apply(new ResourceAllocationChanged(stock.owner(),
                new OwnerOperationId(economy, OwnerOperationId.Kind.RESOURCE_ALLOCATE, 1), plan));
        assertTrue(admitted.allocations().rawRequirements().isEmpty());
        var selected = TimberProductionRequests.select(admitted, forest);
        assertEquals(Set.of("minecraft:oak_log"), selected.availableItems());
        assertTrue(selected.available(tool.id(), source.tree().reference()));
        assertFalse(selected.available(new SubjectId("item:other-axe"), source.tree().reference()));
        assertEquals(List.of(source), io.farfrontier.palemirror.frontier.v3.model.forestry.TimberRanking.rankTrees(RULES, List.of(source), tool, true,
                SurfaceAnchor.at(0, 64, 0), OWNER.subject(), admitted, List.of(), selected.availableItems()));
        assertTrue(TimberProductionRequests.select(stock, forest).availableItems().isEmpty());
        var unavailable = Set.of(source.tree().declaration().id());
        assertFalse(TimberDiscovery.sourceDemand(RULES, forest,
                TimberProductionRequests.discoveryRequirements(admitted, forest, Set.of()), Set.of()).needed());
        var discovery = TimberProductionRequests.discoveryRequirements(admitted, forest, unavailable);
        assertEquals(Map.of("minecraft:oak_log", 1L), discovery);
        assertTrue(TimberDiscovery.sourceDemand(RULES, forest, discovery, unavailable).accepts("minecraft:oak"));
        assertTrue(TimberProductionRequests.discoveryRequirements(stock, forest, unavailable).isEmpty(),
                "without accepted source output, a failed approach does not create demand");
        var cut = source.tree().extract(0, "test:accepted-first-log");
        var completed = forest(Map.of(cut.declaration().id(), new ForestryOwnerState.Source(cut, source.operation(), source.area(), source.grant(), Optional.empty())));
        assertEquals(1, cut.remaining());
        assertTrue(TimberProductionRequests.select(admitted, completed).availableItems().isEmpty(),
                "a standing remainder beyond the accepted quantity cannot grant extra work");
        assertTrue(TimberProductionRequests.discoveryRequirements(admitted, completed, unavailable).isEmpty(),
                "a completed selected visit does not justify discovering its unselected standing remainder");
    }

    @Test void unrelatedAlternativesCannotHideMissingTimberOrMultiplyTheirOwnAdmissions() {
        var sources = new HashMap<TreeId, ForestryOwnerState.Source>();
        for (int i = 0; i < 2 * RULES.forestry().workersPerSettlement() + 1; i++) add(sources, "birch", 2);
        var demand = TimberDiscovery.sourceDemand(RULES, forest(sources), Map.of("minecraft:oak_log", 149L), Set.of());
        assertTrue(demand.needed(), "a full menu of birches does not supply the required oak");
        assertTrue(demand.accepts("minecraft:oak"));
        assertFalse(demand.accepts("minecraft:birch"), "volume discovery must not admit endless irrelevant alternatives");
        for (int i = 0; i < RULES.forestry().workersPerSettlement(); i++) add(sources, "oak", RULES.forestry().cargoItems());
        assertFalse(TimberDiscovery.sourceDemand(RULES, forest(sources), Map.of("minecraft:oak_log", 149L), Set.of()).needed(),
                "a confirmed cycle of sufficient timber ends discovery");
    }

    @Test void anUnservedHeatNeedAcceptsEitherFuelAndClosesWhenTheirCombinedHeatCoversTheGap() {
        var sources = new HashMap<TreeId, ForestryOwnerState.Source>();
        var heat = new io.farfrontier.palemirror.frontier.v3.model.ownership.OwnedProductionDemand.FuelProspect(
                600, Map.of("minecraft:birch_log", 4L), Map.of("minecraft:oak_log", 300L, "minecraft:birch_log", 300L));
        add(sources, "birch", 5);
        var open = TimberDiscovery.sourceDemand(RULES, forest(sources), Map.of(), Set.of(), heat);
        assertTrue(open.accepts("minecraft:oak"));
        assertTrue(open.accepts("minecraft:birch"));
        add(sources, "oak", 1);
        assertFalse(TimberDiscovery.sourceDemand(RULES, forest(sources), Map.of(), Set.of(), heat).needed());
    }

    @Test void manySmallTreesStillNeedVolumeAndWithdrawnDemandStopsTheSearch() {
        var sources = new HashMap<TreeId, ForestryOwnerState.Source>();
        for (int i = 0; i < 2 * RULES.forestry().workersPerSettlement() + 1; i++) add(sources, "oak", 2);
        var forest = forest(sources);
        assertTrue(TimberDiscovery.sourceDemand(RULES, forest, Map.of("minecraft:oak_log", 149L), Set.of()).needed());
        assertFalse(TimberDiscovery.sourceDemand(RULES, forest, Map.of(), Set.of()).needed());
        var reserve = TimberDiscovery.sourceDemand(RULES, ForestryOwnerState.fresh(OWNER), Map.of("minecraft:oak_log", 149L), Set.of());
        assertTrue(reserve.accepts("minecraft:birch"), "a small reserve can still contain an alternate usable species");
    }

    @Test void beginningAnAdmissionPermanentlyConsumesItsExplorationPass() {
        var sources = new HashMap<TreeId, ForestryOwnerState.Source>();
        for (int n = 0; n <= RULES.forestry().workersPerSettlement(); n++) add(sources, "oak", 2);
        var before = forest(sources);
        var need = Map.of("minecraft:oak_log", 1L);
        assertFalse(TimberDiscovery.sourceDemand(RULES, before, need, Set.of()).needed());
        var pass = new FrontierV3OwnedForestryWork.Discovery(before, sources, sources.keySet());
        assertEquals(sources.keySet(), pass.current(before));
        assertTrue(TimberDiscovery.sourceDemand(RULES, before, need, pass.current(before)).needed(),
                "standing trees with no prepared approach must not suppress discovery forever");
        var newSources = new HashMap<>(sources); add(newSources, "oak", 2);
        var added = newSources.values().stream().filter(source -> !sources.containsKey(source.tree().declaration().id())).findFirst().orElseThrow();
        var pending = new ForestryOwnerState(OWNER, 1, sources,
                Optional.of(new ForestryOwnerState.Pending(added.tree().declaration(), added.operation(), added.area())), 0, 0, Map.of());
        assertTrue(pass.current(pending).isEmpty());
        assertTrue(pass.current(before).isEmpty(), "even a subsequently rejected offer cannot revive a consumed discovery pass");
        assertFalse(TimberDiscovery.sourceDemand(RULES, before, need, pass.current(before)).needed());
    }
    @Test void aNewSourceConsumesAnOlderPassEvenWhenThePendingPublicationWasMissed() {
        var sources = new HashMap<TreeId, ForestryOwnerState.Source>(); add(sources, "oak", 2);
        var before = forest(sources);
        var pass = new FrontierV3OwnedForestryWork.Discovery(before, sources, sources.keySet());
        var expanded = new HashMap<>(sources); add(expanded, "oak", 2);
        assertTrue(pass.current(forest(expanded)).isEmpty());
        assertTrue(pass.current(before).isEmpty());
        assertEquals(sources.keySet(), before.sources().keySet(), "exploration does not remove standing resources");
    }

    private static ForestryOwnerState forest(Map<TreeId, ForestryOwnerState.Source> sources) {
        return new ForestryOwnerState(OWNER, 0, sources, Optional.empty(), 0, 0, Map.of());
    }
    private static void add(Map<TreeId, ForestryOwnerState.Source> sources, String species, int logs) {
        int ordinal = sources.size() + 1;
        var origin = new BlockPosition(ordinal * 4, 65, 0);
        var blocks = new HashMap<BlockPosition, BlockExtraction.Block>();
        for (int i = 0; i < logs; i++) blocks.put(origin.offset(0, i, 0), new BlockExtraction.Block("minecraft:" + species + "_log", Map.of("axis", "y")));
        var tree = new TreeDescriptor(new TreeId(new UUID(0, ordinal)), 1, "minecraft:tree", "minecraft:" + species, origin, TreeBlocks.capture(origin, blocks));
        var area = new SiteUseState.Area(new SubjectId("area:tree-" + ordinal), SiteUseState.Kind.FORESTRY,
                new BlockVolume(origin, origin.offset(0, logs - 1, 0)), Set.of(OWNER.subject()));
        sources.put(tree.id(), new ForestryOwnerState.Source(ForestTree.initial(tree), new SiteUseState.Operation(area.kind(), area.id()),
                area, new SiteUseState.Grant(area.id(), area.kind(), OWNER.subject(), ordinal), Optional.empty()));
    }
}
