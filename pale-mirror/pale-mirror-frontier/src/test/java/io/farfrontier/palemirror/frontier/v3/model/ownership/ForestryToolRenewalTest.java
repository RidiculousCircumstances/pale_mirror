package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockVolume;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Economic batch/capital boundary, not native work or issued replacement proof. */
class ForestryToolRenewalTest {
    private static final FrontierBootstrap BOOTSTRAP = FrontierBootstrapper.create(new WorldId("test:forestry-renewal"), 140);
    private static final FrontierRuleset RULES = FrontierRulesets.installed("frontier-v3-natural-resources-r41");
    private static final SubjectId HOME = BOOTSTRAP.settlements().getFirst().id();
    private static final List<ResidentProfile> LIVING = BOOTSTRAP.settlements().getFirst().residents().stream()
            .map(value -> HumanPopulation.initialProfile(BOOTSTRAP, value, 0)).toList();
    private static ForestryOwnerState forest() { return forest(3, 3); }
    private static ForestryOwnerState forest(int... sizes) {
        var sources = new HashMap<TreeId, ForestryOwnerState.Source>();
        for (int n = 0; n < sizes.length; n++) {
            var origin = new BlockPosition(n * 32, 64, 0); var log = new BlockExtraction.Block("minecraft:oak_log", Map.of("axis", "y"));
            var logs = new HashMap<BlockPosition, BlockExtraction.Block>();
            for (int height = 0; height < sizes[n]; height++) logs.put(origin.offset(0, height, 0), log);
            var tree = new TreeDescriptor(new TreeId(new UUID(0, n + 1)), 1, "minecraft:oak", "minecraft:oak", origin, TreeBlocks.capture(origin, logs));
            var id = new SubjectId("area:renewal-" + n);
            var area = new SiteUseState.Area(id, SiteUseState.Kind.FORESTRY, new BlockVolume(origin, origin.offset(15, 32, 15)), Set.of(HOME));
            sources.put(tree.id(), new ForestryOwnerState.Source(ForestTree.initial(tree), new SiteUseState.Operation(SiteUseState.Kind.FORESTRY, id), area,
                    new SiteUseState.Grant(id, SiteUseState.Kind.FORESTRY, HOME, n + 1), Optional.empty()));
        }
        return new ForestryOwnerState(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.FORESTRY, HOME), 0, sources, Optional.empty(), 0, 0, Map.of());
    }
    private static EquipmentStockProjection.Unit axe(String id, int usableWear) {
        var definition = RULES.tools().require("minecraft:iron_axe");
        return new EquipmentStockProjection.Unit(new SubjectId("item:" + id), definition.itemKind(),
                new ItemCondition(definition.durability(), definition.durability() - definition.maintenanceReserve() - usableWear));
    }
    @Test void oneMissingLogCannotBeFundedByPoolingAxesUnableToStartItsWholeTree() {
        var demand = OwnedForestryEquipmentDemand.read(RULES, forest(), LIVING, 1, false);
        assertEquals(3, demand.getFirst().plannedWear(), "the actual next extraction batch is three logs, even if only one is missing");
        var weak = List.of(axe("weak-a", 2), axe("weak-b", 2));
        var deficit = EquipmentStockProjection.deficits(RULES.tools(), weak, demand).getFirst();
        assertEquals(1, deficit.missingUnits(), "four pooled wear units cannot make either weak axe execute a three-log batch");
        assertTrue(EquipmentStockProjection.deficits(RULES.tools(), List.of(axe("exact-batch", 3)), demand).isEmpty());
    }
    @Test void individuallyUsableAxesCannotCoverAThirdTreeWithTheirCombinedUnusableRemainders() {
        var demands = OwnedForestryEquipmentDemand.read(RULES, forest(6, 6, 6), LIVING, 13, false);
        assertEquals(18, demands.getFirst().plannedWear());
        var units = List.of(axe("ten", 10), axe("eight", 8));
        var deficit = EquipmentStockProjection.deficits(RULES.tools(), units, demands).getFirst();
        assertEquals(0, deficit.missingUnits(), "both axes can still begin work, so this is advance renewal rather than already lost workers");
        assertEquals(6, deficit.missingWear(), "after two whole trees the remainders four and two cannot fund the third");
    }
    @Test void continuingIndustryKeepsBatchCapacityWhileTimberIsCoveredAndReordersBeforeItsLastBatchIsSpent() {
        var oneTree = forest(6);
        var covered = OwnedForestryEquipmentDemand.read(RULES, oneTree, LIVING, 0, true);
        assertEquals(1, covered.getFirst().concurrentUnits());
        assertFalse(EquipmentStockProjection.deficits(RULES.tools(), List.of(axe("not-batch-capable", 5)), covered).isEmpty(),
                "stocked logs cannot hide lost productive equipment for a continuing food/fuel industry");
        var active = OwnedForestryEquipmentDemand.read(RULES, oneTree, LIVING, 1, true);
        var deficit = EquipmentStockProjection.deficits(RULES.tools(), List.of(axe("last-batch", 6)), active).getFirst();
        assertEquals(0, deficit.missingUnits()); assertEquals(6, deficit.missingWear(), "replacement is requested before the last executable batch is consumed");
        assertTrue(EquipmentStockProjection.deficits(RULES.tools(), List.of(axe("two-batches", 12)), active).isEmpty(),
                "the reserve is usable work, not an order for one spare item regardless of durability");
        assertTrue(OwnedForestryEquipmentDemand.read(RULES, oneTree, LIVING, 0, false).isEmpty());
        assertTrue(OwnedForestryEquipmentDemand.read(RULES, ForestryOwnerState.fresh(oneTree.owner()), LIVING, 0, true).isEmpty());
    }
    @Test void parallelWorkRequestsRenewalBeforeLastServiceableAxeIsGoneAndDoesNotCreateIdleSpareDemand() {
        var demand = OwnedForestryEquipmentDemand.read(RULES, forest(), LIVING, 4, false);
        assertEquals(2, demand.getFirst().concurrentUnits()); assertEquals(6, demand.getFirst().plannedWear());
        assertTrue(EquipmentStockProjection.deficits(RULES.tools(), List.of(axe("a", 3), axe("b", 3)), demand).isEmpty());
        var units = List.of(axe("a", 2), axe("b", 3));
        var deficit = EquipmentStockProjection.deficits(RULES.tools(), units, demand).getFirst();
        assertEquals(1, deficit.missingUnits());
        assertTrue(units.stream().allMatch(value -> value.condition().usable()), "renewal is requested while both physical axes still exist");
        assertTrue(OwnedForestryEquipmentDemand.read(RULES, forest(), LIVING, 0, false).isEmpty());
        assertTrue(OwnedForestryEquipmentDemand.read(RULES, ForestryOwnerState.fresh(forest().owner()), LIVING, 1, false).isEmpty());
    }
}
