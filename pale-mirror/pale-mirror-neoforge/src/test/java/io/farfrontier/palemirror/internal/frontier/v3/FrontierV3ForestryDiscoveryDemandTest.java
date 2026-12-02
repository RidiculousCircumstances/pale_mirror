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
