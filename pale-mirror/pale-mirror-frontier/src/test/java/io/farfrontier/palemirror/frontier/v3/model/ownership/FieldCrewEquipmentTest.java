package io.farfrontier.palemirror.frontier.v3.model.ownership;

import static org.junit.jupiter.api.Assertions.*;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;
import java.util.stream.*;
import org.junit.jupiter.api.Test;

/** The plan keeps tools ready for the same crew that staffing calls to the field. */
class FieldCrewEquipmentTest {
    private static FrontierRuleset with(FrontierRuleset base, SettlementLabourRules labour, String id) {
        return new FrontierRuleset(id, base.schemaVersion(), base.cadence(), base.spatial(), base.rates(),
                base.facilityCapacity(), base.combat(), base.hiveCommand(), base.residentLife(), base.resourceHarvestColdTravelTicksPerEdge(),
                base.workCatalog(), base.goodsTrade(), base.initialSettlementStocks(), labour, base.expedition(), base.extraction(),
                base.execution(), base.production(), base.fields(), base.tools(), base.worldLayout(), base.forestry(),
                base.security(), base.ranged(), base.clinical(), base.genesis());
    }
    private static CultivationWorkload ripeField(FrontierRuleset rules, int size, boolean admitted) {
        var world = FrontierBootstrapper.create(new WorldId("test:field-crew"), 140, rules); var home = world.settlements().getFirst();
        var floor = new BlockPosition(0, 63, 0); var site = new SubjectId("site:field-crew");
        var cells = IntStream.range(0, size).mapToObj(index -> { var soil = SurfaceAnchor.at(index % 16, 63, index / 16);
            return new ResourceFieldLayout.Cell(new ResourceFieldLayout.CellId(index + 1), soil.support().offset(0, 1, 0), soil, soil); }).toList();
        var layout = new ResourceFieldLayout(1, size + 1, cells, List.of());
        var farm = home.structures().stream().filter(building -> building.kind() == StructureKind.FARM).findFirst().orElseThrow();
        var soils = cells.stream().collect(Collectors.toMap(ResourceFieldLayout.Cell::id, cell -> ResourceFieldCycle.Soil.DIRT));
        var declaration = new ResourceSiteDeclaration(site, home.id(), farm.id(), ResourceSiteKind.WHEAT_FIELD, new FieldLandOrigin(FieldLandOrigin.Kind.SURVEYED, soils));
        var ripe = cells.stream().collect(Collectors.toMap(ResourceFieldLayout.Cell::id,
                cell -> new ResourceFieldCycle.CellState(ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.Crop.MATURE, ResourceSiteLifecycle.MATURE_STAGE, false, false)));
        var untouched = cells.stream().collect(Collectors.toMap(ResourceFieldLayout.Cell::id,
                cell -> new ResourceFieldCycle.CellState(ResourceFieldCycle.Soil.DIRT, ResourceFieldCycle.Crop.ABSENT, 0, false, false)));
        var bare = new ResourceSiteState(Map.of(), Map.of(), Map.of()).declare(declaration, ResourceFieldCycle.restore(site, layout, 1, untouched));
        var fields = bare.replace(bare.site(site), ResourceFieldCycle.restore(site, layout, 1, ripe));
        var people = IntStream.range(0, home.residents().size()).mapToObj(index -> HumanPopulation.initialProfile(world, home.residents().get(index), index)).toList();
        var schedule = SettlementDailySchedule.from(rules.residentLife()); var stores = Map.of(ResourceSiteKind.WHEAT_FIELD, List.of(floor)); var need = Map.of(ResourceSiteKind.WHEAT_FIELD, 1_000L);
        return admitted ? CultivationWorkload.admitted(world, schedule, fields, home.id(), people, need, ResidentWorkPermissions.none(), stores, Map.of(),
                    new CultivationWorkload.ExecutionScope(Map.of(site, soils.keySet()), Set.of()))
                : CultivationWorkload.assess(world, schedule, fields, home.id(), people, need, ResidentWorkPermissions.none(), stores, Map.of());
    }
    private static int hoes(CultivationWorkload work) { return work.equipmentNeeds().stream().mapToInt(need -> need.concurrentUnits()).max().orElseThrow(); }

    @Test void everyHandCalledToTheHarvestHasAToolPlanned() {
        var base = FrontierRulesets.withCrewsFollowingWork(FrontierRulesets.installed("frontier-v3-clinical-care-r35"), "test-crews");
        var whole = with(base, base.labour().equippingWholeCrew(), "test-equipped-crews");
        int called = ripeField(base, 256, true).staffing().targetWorkers();
        assertEquals(called, ripeField(whole, 256, true).staffing().targetWorkers(), "the rule does not change who is called");
        int before = hoes(ripeField(base, 256, false)), now = hoes(ripeField(whole, 256, false));
        assertTrue(before < called, () -> "earlier rules plan fewer hoes than hands: " + before + " of " + called + ", now " + now);
        assertTrue(now >= called, () -> now + " of " + called);
        assertNotEquals(base.labour().canonicalText(), whole.labour().canonicalText());
    }
    @Test void onlyTheNewestRulesEquipTheWholeCrew() {
        assertFalse(FrontierRulesets.installed("frontier-v3-natural-solo-30-r16").labour().equipsWholeCrew());
        assertTrue(FrontierRulesets.installed("frontier-v3-natural-solo-30-r17").labour().equipsWholeCrew());
    }
}
