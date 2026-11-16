package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockVolume;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.tooling.*;
import io.farfrontier.palemirror.frontier.v3.worldgen.WorldTerrainSurvey;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Actual mixed-source tool coverage, not native mining or manufactured stock. */
class MiningToolRenewalTest {
    private static final FrontierBootstrap BOOTSTRAP = FrontierBootstrapper.create(new WorldId("test:mining-renewal"), 140);
    private static final FrontierRuleset RULES = FrontierRulesets.installed("frontier-v3-natural-resources-r41");
    private static final SubjectId HOME = BOOTSTRAP.settlements().getFirst().id();
    private static final List<ResidentProfile> LIVING = BOOTSTRAP.settlements().getFirst().residents().stream()
            .map(value -> HumanPopulation.initialProfile(BOOTSTRAP, value, 0)).toList();
    private static ExtractionOwnerState mines(int count) {
        var materials = RULES.extraction().nativeSources().orElseThrow().materials();
        var stone = RULES.extraction().source();
        var dirt = materials.stream().filter(value -> value.before().kind().equals("minecraft:dirt")).findFirst().orElseThrow();
        var iron = materials.stream().filter(value -> value.before().kind().equals("minecraft:iron_ore")).findFirst().orElseThrow();
        var sources = new HashMap<SubjectId, ExtractionOwnerState.Source>();
        for (int n = 0; n < count; n++) {
            var areaId = new SubjectId("area:mine-" + n); var id = new SubjectId("mine:renewal-" + n);
            var origin = new BlockPosition(n * 32, 64, 0); var standing = new SurfaceAnchor(origin.offset(-1, 0, 0));
            var layout = ExtractionLayout.surveyed(List.of(new ExtractionLayout.Cell(1, origin.offset(0, 2, 0), standing, stone, Set.of()),
                    new ExtractionLayout.Cell(2, origin.offset(0, 1, 0), standing, dirt, Set.of(1L)),
                    new ExtractionLayout.Cell(3, origin, standing, iron, Set.of(2L))), List.of(standing), standing, Map.of(standing.support(), stone.before()));
            var target = new NativeMineralTarget(areaId, iron.id(), origin, FacilityFacing.WEST, standing);
            var site = new ExtractionSite(id, HOME, layout, Set.of(), new ExtractionOrigin.Surveyed(WorldTerrainSurvey.Producer.NATIVE_GENERATOR,
                    BOOTSTRAP.worldId(), "a".repeat(64), target));
            var area = new SiteUseState.Area(areaId, SiteUseState.Kind.EXTRACTION,
                    new BlockVolume(origin.offset(-16, -4, -16), origin.offset(15, 16, 15)), Set.of(HOME));
            sources.put(id, new ExtractionOwnerState.Source(ExtractionDeposit.initial(site, Set.of(1L, 2L, 3L)),
                    new SiteUseState.Operation(SiteUseState.Kind.EXTRACTION, id), Map.of(areaId, area),
                    Set.of(new SiteUseState.Grant(areaId, SiteUseState.Kind.EXTRACTION, HOME, n + 1)), Optional.empty()));
        }
        return new ExtractionOwnerState(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.EXTRACTION, HOME), 0, sources, Optional.empty(), 0, 0, Map.of());
    }
    private static EquipmentStockProjection.Unit tool(String id, String kind, int usableWear) {
        var definition = RULES.tools().require("minecraft:" + kind);
        return new EquipmentStockProjection.Unit(new SubjectId("item:" + id), definition.itemKind(),
                new ItemCondition(definition.durability(), definition.durability() - definition.maintenanceReserve() - usableWear));
    }
    private static List<EquipmentDemand> demands(int sources) {
        return OwnedMiningEquipmentDemand.read(RULES, mines(sources), LIVING, Map.of("minecraft:raw_iron", 2L));
    }
    @Test void oneHealthyPickAndShovelCoverSequentialStoneSoilAndIronInOneSource() {
        var demands = demands(1);
        assertTrue(EquipmentStockProjection.deficits(RULES.tools(), List.of(tool("pick", "stone_pickaxe", 100), tool("shovel", "stone_shovel", 100)), demands).isEmpty(),
                "the same pick handles stone then iron; one source cannot employ two miners at once");
        assertEquals(4, demands.stream().mapToLong(EquipmentDemand::plannedWear).sum(), "actual operation wear remains one stone + one soil + two iron");
        assertTrue(OwnedMiningEquipmentDemand.read(RULES, mines(1), LIVING, Map.of()).isEmpty(), "covered materials do not order idle mining equipment");
    }
    @Test void independentSourcesStillNeedIndependentUsablePicks() {
        var demands = demands(2); var shovel = tool("shovel", "stone_shovel", 100); var secondShovel = tool("shovel-2", "stone_shovel", 100);
        var picks = List.of(tool("pick", "stone_pickaxe", 100), shovel, secondShovel);
        var deficits = EquipmentStockProjection.deficits(RULES.tools(), picks, demands);
        assertEquals(1, deficits.size()); assertEquals(1, deficits.getFirst().missingUnits());
        var covered = new ArrayList<>(picks); covered.add(tool("pick-2", "stone_pickaxe", 100));
        assertTrue(EquipmentStockProjection.deficits(RULES.tools(), covered, demands).isEmpty());
    }
    @Test void fragmentsCannotBePooledIntoOneIronCutAndShovelsCannotCoverPicks() {
        var demands = demands(1);
        var deficits = EquipmentStockProjection.deficits(RULES.tools(), List.of(tool("pick-a", "stone_pickaxe", 1),
                tool("pick-b", "stone_pickaxe", 1), tool("shovel", "stone_shovel", 100)), demands);
        assertEquals(1, deficits.size()); assertEquals(1, deficits.getFirst().missingUnits());
        assertEquals(3, deficits.getFirst().missingWear(), "two one-wear fragments cannot service the pending two-wear iron operation");
    }
}
