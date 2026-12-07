package io.farfrontier.palemirror.internal.frontier.v3;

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

    @Test void unrequestedTimberIsNotAnExecutableSourceEvenWithAUsableTreeAndAxe() throws Exception {
        var sources = new HashMap<TreeId, ForestryOwnerState.Source>(); add(sources, "oak", 2);
        var tool = new ExactItemStack(new SubjectId("item:axe"), OWNER.subject(), "minecraft:iron_axe", 1,
                new InventoryCustody.ContainerSlot(new SubjectId("container:tools"), 0), new ItemCondition(250, 0));
        assertTrue(TreeFelling.affordableLogs(sources.values().iterator().next().tree(), tool, RULES) > 0);
        var stock = ResourceStockState.fresh(new CanonicalOwnerId(OWNER.world(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, OWNER.subject()),
                FungibleResourceLedger.empty(), Map.of(OWNER, Set.of(io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.FORESTRY)), ResourceStockSources.fresh(List.of()));
        var rank = FrontierV3OwnedForestryWork.class.getDeclaredMethod("rankTrees", FrontierRuleset.class, List.class,
                ExactItemStack.class, boolean.class, SurfaceAnchor.class, SubjectId.class, ResourceStockState.class, List.class);
        rank.setAccessible(true);
        assertTrue(((List<?>) rank.invoke(null, RULES, List.copyOf(sources.values()), tool, true,
                SurfaceAnchor.at(0, 64, 0), OWNER.subject(), stock, List.of())).isEmpty(),
                "no raw timber need means no source to admit, rather than an axe pickup immediately followed by return");
    }

    @Test void unrelatedAlternativesCannotHideMissingTimberOrMultiplyTheirOwnAdmissions() {
        var sources = new HashMap<TreeId, ForestryOwnerState.Source>();
        for (int i = 0; i < 2 * RULES.forestry().workersPerSettlement() + 1; i++) add(sources, "birch", 2);
        var demand = FrontierV3OwnedForestry.sourceDemand(RULES, forest(sources), Map.of("minecraft:oak_log", 149L), Set.of());
        assertTrue(demand.needed(), "a full menu of birches does not supply the required oak");
        assertTrue(demand.accepts("minecraft:oak"));
        assertFalse(demand.accepts("minecraft:birch"), "volume discovery must not admit endless irrelevant alternatives");
        for (int i = 0; i < RULES.forestry().workersPerSettlement(); i++) add(sources, "oak", RULES.forestry().cargoItems());
        assertFalse(FrontierV3OwnedForestry.sourceDemand(RULES, forest(sources), Map.of("minecraft:oak_log", 149L), Set.of()).needed(),
                "a confirmed cycle of sufficient timber ends discovery");
    }

    @Test void anUnservedHeatNeedAcceptsEitherFuelAndClosesWhenTheirCombinedHeatCoversTheGap() {
        var sources = new HashMap<TreeId, ForestryOwnerState.Source>();
        var heat = new io.farfrontier.palemirror.frontier.v3.model.ownership.OwnedProductionDemand.FuelProspect(
                600, Map.of("minecraft:birch_log", 4L), Map.of("minecraft:oak_log", 300L, "minecraft:birch_log", 300L));
        add(sources, "birch", 5);
        var open = FrontierV3OwnedForestry.sourceDemand(RULES, forest(sources), Map.of(), Set.of(), heat);
        assertTrue(open.accepts("minecraft:oak"));
        assertTrue(open.accepts("minecraft:birch"));
        add(sources, "oak", 1);
        assertFalse(FrontierV3OwnedForestry.sourceDemand(RULES, forest(sources), Map.of(), Set.of(), heat).needed());
    }

    @Test void manySmallTreesStillNeedVolumeAndWithdrawnDemandStopsTheSearch() {
        var sources = new HashMap<TreeId, ForestryOwnerState.Source>();
        for (int i = 0; i < 2 * RULES.forestry().workersPerSettlement() + 1; i++) add(sources, "oak", 2);
        var forest = forest(sources);
        assertTrue(FrontierV3OwnedForestry.sourceDemand(RULES, forest, Map.of("minecraft:oak_log", 149L), Set.of()).needed());
        assertFalse(FrontierV3OwnedForestry.sourceDemand(RULES, forest, Map.of(), Set.of()).needed());
        var reserve = FrontierV3OwnedForestry.sourceDemand(RULES, ForestryOwnerState.fresh(OWNER), Map.of("minecraft:oak_log", 149L), Set.of());
        assertTrue(reserve.accepts("minecraft:birch"), "a small reserve can still contain an alternate usable species");
    }

    @Test void beginningAnAdmissionPermanentlyConsumesItsExplorationPass() {
        var sources = new HashMap<TreeId, ForestryOwnerState.Source>();
        for (int n = 0; n <= RULES.forestry().workersPerSettlement(); n++) add(sources, "oak", 2);
        var before = forest(sources);
        var need = Map.of("minecraft:oak_log", 1L);
        assertFalse(FrontierV3OwnedForestry.sourceDemand(RULES, before, need, Set.of()).needed());
        var pass = new FrontierV3OwnedForestryWork.Discovery(before, sources, sources.keySet());
        assertEquals(sources.keySet(), pass.current(before));
        assertTrue(FrontierV3OwnedForestry.sourceDemand(RULES, before, need, pass.current(before)).needed(),
                "standing trees with no prepared approach must not suppress discovery forever");
        var newSources = new HashMap<>(sources); add(newSources, "oak", 2);
        var added = newSources.values().stream().filter(source -> !sources.containsKey(source.tree().declaration().id())).findFirst().orElseThrow();
        var pending = new ForestryOwnerState(OWNER, 1, sources,
                Optional.of(new ForestryOwnerState.Pending(added.tree().declaration(), added.operation(), added.area())), 0, 0, Map.of());
        assertTrue(pass.current(pending).isEmpty());
        assertTrue(pass.current(before).isEmpty(), "even a subsequently rejected offer cannot revive a consumed discovery pass");
        assertFalse(FrontierV3OwnedForestry.sourceDemand(RULES, before, need, pass.current(before)).needed());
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
