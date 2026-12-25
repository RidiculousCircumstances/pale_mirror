package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurfaceClimate;
import java.util.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyReservePlanner.Rate;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** A viable crop may mature after the demand stability period. That period
 * cannot prevent all development while the declared economic horizon covers it. */
class OwnedFieldLandPlanningTest {
    @Test void aFullPantryDoesNotCancelProspectingWhenLandCannotRenewConsumption() {
        var rate = Rate.of(1, 3000);
        var shortage = new CultivationLandPlanning.Observation(ResourceSiteKind.WHEAT_FIELD, 0, 1, 1, 1,
                1, 0, 1, 600, 24000, 1,
                io.farfrontier.palemirror.frontier.v3.model.agriculture.CultivationAreaPlanner.Reason.SUITABLE_LAND_LIMIT,
                "SEARCH_LIMIT_REACHED", rate, rate, Rate.of(1, 21000), FieldDevelopmentLand.SearchObservation.absent());
        assertTrue(shortage.needsProspecting());
    }

    private static CultivationWorkload.Staffing staffing(FrontierBootstrap bootstrap, SettlementDailySchedule schedule,
            ResourceSiteState fields, SubjectId home, List<ResidentProfile> workers, Map<ResourceSiteKind, Long> missing,
            List<BlockPosition> stores) {
        return staffing(bootstrap, schedule, fields, home, workers, missing, stores, Map.of());
    }
    private static CultivationWorkload.Staffing staffing(FrontierBootstrap bootstrap, SettlementDailySchedule schedule,
            ResourceSiteState fields, SubjectId home, List<ResidentProfile> workers, Map<ResourceSiteKind, Long> missing,
            List<BlockPosition> stores, Map<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region,
                    io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain> surveys) {
        var ports = new EnumMap<ResourceSiteKind, List<BlockPosition>>(ResourceSiteKind.class);
        bootstrap.ruleset().fields().crops().forEach(crop -> ports.put(crop.kind(), stores));
        return CultivationWorkload.assess(bootstrap, schedule, fields, home, workers, missing,
                ResidentWorkPermissions.none(), ports, surveys).staffing();
    }

    @Test void aFieldOutsideGenesisUsesItsObservedClimateForStaffingCapacityAndGrowth() {
        var state=NaturalFirstFieldTest.world(new SurfaceClimate("test:wet",700,700,true,false));
        var boot=state.bootstrap();var home=boot.settlements().getFirst();var data=boot.terrain().surveyedTerrain().orElseThrow().data();
        int baseX=(boot.bounds().minX()+15)>>4,baseZ=(boot.bounds().minZ()+15)>>4;
        var region=java.util.stream.IntStream.range(baseX,baseX+32).mapToObj(x->new io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region(x,baseZ))
                .filter(value->!data.tiles().containsKey(value)).findFirst().orElseThrow();
        var wet=new io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain(data.minY(),data.maxY(),data.palette(),data.climates(),Map.of(region,data.tiles().values().iterator().next()));
        var surveys=Map.of(region,wet);var soil=SurfaceAnchor.at(region.x()*16,63,region.z()*16);
        var id=new SubjectId("site:survey-only-staffing");var cell=new ResourceFieldLayout.CellId(1);
        var layout=new ResourceFieldLayout(1,2,List.of(new ResourceFieldLayout.Cell(cell,soil.support().offset(0,1,0),soil,soil)),List.of());
        var farm=home.structures().stream().filter(building->building.kind()==StructureKind.FARM).findFirst().orElseThrow();
        var declaration=new ResourceSiteDeclaration(id,home.id(),farm.id(),ResourceSiteKind.WHEAT_FIELD,new FieldLandOrigin(FieldLandOrigin.Kind.SURVEYED,Map.of(cell,ResourceFieldCycle.Soil.DIRT)));
        var ground=ResourceFieldCycle.restore(id,layout,1,Map.of(cell,new ResourceFieldCycle.CellState(ResourceFieldCycle.Soil.DIRT,ResourceFieldCycle.Crop.ABSENT,0,false,false)));
        var fields=state.resourceSites().declare(declaration,ground).planSowing(id,Set.of(cell));
        var worker=HumanPopulation.initialProfile(boot,home.residents().getFirst(),0);var workers=List.of(worker);
        var schedule=SettlementDailySchedule.from(boot.ruleset().residentLife());var stores=List.of(soil.support());var need=Map.of(ResourceSiteKind.WHEAT_FIELD,1L);
        assertEquals(0,FieldAgronomy.yield(boot,ResourceSiteKind.WHEAT_FIELD,layout.cells().getFirst().crop()));
        assertEquals(0,staffing(boot,schedule,fields,home.id(),workers,need,stores).targetWorkers());
        assertEquals(1,staffing(boot,schedule,fields,home.id(),workers,need,stores,surveys).targetWorkers());
        var tool=boot.ruleset().tools().require("minecraft:wooden_hoe");
        var held=new ExactItemStack(new SubjectId("item:survey-only-hoe"),home.id(),tool.itemKind(),1,new InventoryCustody.Actor(worker.id()),tool.pristine());
        var window=new SupplyPlanningWindow(96_000);var ports=Map.of(ResourceSiteKind.WHEAT_FIELD,stores);
        assertTrue(FieldSupplyCapacity.read(boot,home.id(),fields,workers,List.of(held),ports,Map.of(),window).isEmpty());
        assertFalse(FieldSupplyCapacity.read(boot,home.id(),fields,workers,List.of(held),ports,Map.of(),window,surveys,OptionalLong.of(0)).isEmpty());
        var crop=layout.cells().getFirst().crop();
        assertEquals(0,FieldAgronomy.growthStagesBetween(boot,crop,0,24_000));
        assertTrue(FieldAgronomy.growthStagesBetween(boot,crop,0,24_000,surveys)>0);
        var dry=new io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain(data.minY(),data.maxY(),data.palette(),List.of(new SurfaceClimate("test:dry",1600,0,false,false)),wet.tiles());
        assertEquals(0,staffing(boot,schedule,fields,home.id(),workers,need,stores,Map.of(region,dry)).targetWorkers());
        assertTrue(CultivationWorkload.assess(boot, schedule, fields, home.id(), workers, need, ResidentWorkPermissions.none(),
                ports, Map.of(region, dry)).equipmentNeeds().isEmpty(), "unproductive soil must not fund tools for nonexistent output");
        var foreign = new ResidentProfile(worker.id(), worker.householdId(), new SubjectId("settlement:foreign"), worker.role(),
                worker.name(), worker.birthTick(), worker.skills(), worker.capabilities(), worker.characteristics(), worker.combatStyle(), worker.combatProfile());
        assertTrue(CultivationWorkload.assess(boot, schedule, fields, home.id(), List.of(foreign), need,
                ResidentWorkPermissions.none(), ports, surveys).potentialWorkers().isEmpty());
        assertEquals(0,FieldAgronomy.growthStagesBetween(boot,crop,0,24_000,Map.of(region,dry)));
    }
    @Test void observedDryParcelDoesNotSpendTheWalkingBudgetOrMasqueradeAsAnUnreachableField() {
        var state=NaturalFirstFieldTest.world(new SurfaceClimate("test:dry",1600,0,false,false));
        var home=state.bootstrap().settlements().getFirst();
        var farm=home.structures().stream().filter(building->building.kind()==StructureKind.FARM).findFirst().orElseThrow();
        var start=FrontierTraversalPlan.facilityPorts(farm).stream().flatMap(port->port.exteriorApproach().stream()).findFirst().orElseThrow();
        var id=new SubjectId("test:dry-parcel");
        var area=new io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Area(id,
                io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Kind.CULTIVATION,
                new BlockVolume(start.support().offset(-32,-16,-8),start.support().offset(-17,16,7)),Set.of(home.id()));
        var rights=new io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState(0,Map.of(id,area),Map.of());
        var input=new FieldDevelopmentLand.Input(state,state.resourceSites(),rights,RegionalColumnSet.fromPositions(List.of()));
        var survey=FieldDevelopmentLand.survey(input,home.id(),List.of(),8);
        assertTrue(survey.cells().isEmpty());
        assertEquals(0,survey.searchObservation().walkExamined());
        assertTrue(survey.searchObservation().checks().getOrDefault("CLIMATE_UNSUITABLE_OR_UNKNOWN",0L)>0);
        assertEquals("NO_SUITABLE_CONFIRMED_CELLS",survey.emptyReason());
    }
    @Test void aNewDryObservationCannotFallBackToTheOldWetClimate() {
        var geometry = NaturalFirstFieldTest.world(new SurfaceClimate("test:wet", 700, 700, true, false));
        var boot = geometry.bootstrap();
        var initial = boot.terrain().surveyedTerrain().orElseThrow().data();
        var region = initial.tiles().keySet().iterator().next();
        var crop = new BlockPosition(region.x() * 16, 64, region.z() * 16);
        assertTrue(FieldAgronomy.yield(boot, ResourceSiteKind.WHEAT_FIELD, crop) > 0);
        var dry = new io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain(initial.minY(), initial.maxY(), initial.palette(),
                List.of(new SurfaceClimate("test:desert", 1600, 0, false, false)), Map.of(region, initial.tiles().get(region)));
        assertEquals(0, FieldAgronomy.yield(boot, ResourceSiteKind.WHEAT_FIELD, crop, Map.of(region, dry)));
        assertThrows(IllegalArgumentException.class, () -> FieldAgronomy.growthPeriods(boot, crop, Map.of(region, dry)));
        assertTrue(FieldAgronomy.yield(boot, ResourceSiteKind.WHEAT_FIELD, crop, Map.of()) > 0);
    }

    @Test void independentFieldCapacityUsesTheActualToolHolderAndNoFutureLandOrEquipment() {
        var geometry = NaturalFirstFieldTest.world(new SurfaceClimate("test:field-capacity", 700, 700, true, false));
        var boot = geometry.bootstrap(); var home = boot.settlements().getFirst(); var rules = boot.ruleset();
        var workers = home.residents().stream().map(value -> HumanPopulation.initialProfile(boot, value, 0)).limit(2).toList();
        var registration = new WorldRegistration(new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.WORLD_REGISTRATION, new SubjectId("world:capacity")), UUID.randomUUID(), boot.seed(), "a".repeat(64));
        var empty = CultivationOwnerState.fresh(registration, home.id());
        var stores = List.of(home.structures().getFirst().anchor()); var crop = ResourceSiteKind.WHEAT_FIELD;
        var candidate = finish(new CultivationLandPlanning(FieldDevelopmentLand.Input.owned(geometry, empty.fields(), geometry.siteUses(), Map.of()), empty,
                crop, 10, Rate.ZERO, workers, SettlementDailySchedule.from(rules.residentLife()), stores));
        var mature = candidate.fields();
        for (var entry : candidate.fields().cycles().entrySet()) {
            var cycle = ResourceFieldCycle.seeded(entry.getKey(), entry.getValue().layout(), entry.getValue().epoch());
            for (int stage = 0; stage < ResourceSiteLifecycle.MATURE_STAGE; stage++) cycle = cycle.advanceGrowthStage();
            mature = mature.replace(mature.site(entry.getKey()), cycle);
        }
        var tool = rules.tools().require("minecraft:wooden_hoe");
        var held = new ExactItemStack(new SubjectId("item:sole-hoe"), home.id(), tool.itemKind(), 1,
                new InventoryCustody.Actor(workers.getLast().id()), tool.pristine());
        var window = new SupplyPlanningWindow(rules.residentLife().dayTicks()); var ports = Map.of(crop, stores);
        assertTrue(FieldSupplyCapacity.read(boot, home.id(), empty.fields(), workers, List.of(held), ports, Map.of(), window).isEmpty(), "survey options are not admitted land");
        assertTrue(FieldSupplyCapacity.read(boot, home.id(), mature, workers, List.of(), ports, Map.of(), window).isEmpty(), "planned manufacture is not a usable hoe");
        var processes = FieldSupplyCapacity.read(boot, home.id(), mature, workers, List.of(held), ports, Map.of(), window);
        assertFalse(processes.isEmpty());
        assertEquals(Set.of(workers.getLast().id().value()), processes.getFirst().labourCapacity().keySet(), "do not attribute a held tool to a different worker");
        assertFalse(processes.getFirst().releases().isEmpty());

        // Leave exactly enough shared labour for the first nearby harvest.
        // The other optional cells must not make that harvest cost the worst
        // trip on the entire field, nor spend this labour again afterwards.
        var first = mature.cycles().values().stream().flatMap(cycle -> cycle.layout().cells().stream())
                .min(Comparator.comparingInt((ResourceFieldLayout.Cell cell) -> cell.crop().x())
                        .thenComparingInt(cell -> cell.crop().z()).thenComparingInt(cell -> cell.crop().y())).orElseThrow();
        var nearbyStore = List.of(first.crop());
        var process = FieldSupplyCapacity.read(boot, home.id(), mature, workers, List.of(held), Map.of(crop, nearbyStore), Map.of(), window).getFirst();
        var estimate = new FieldWorkForecast(boot, SettlementDailySchedule.from(rules.residentLife()), List.of(workers.getLast()), crop, List.of(held), nearbyStore);
        var firstCycle = mature.cycles().values().stream().filter(cycle -> cycle.layout().cells().contains(first)).findFirst().orElseThrow();
        var source = estimate.source(new FieldSupplyCapacity.Cell(first.crop(), firstCycle.cell(first.id()), false, crop));
        var allocation = new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation(List.of(process),
                Map.of(crop.resourceKind(), 0L), Map.of(), Map.of(workers.getLast().id().value(), source.harvest()), Map.of(), Map.of(crop.resourceKind(), 1L));
        var selected = allocation.allocate(crop.resourceKind(), source.yield(), window.ticks(), Set.of(process.id()));
        assertEquals(source.yield(), selected.quantity(), "later optional cells cannot increase the first nearby harvest's cost");
        assertEquals(0, selected.next().allocate(crop.resourceKind(), 1, window.ticks(), Set.of(process.id())).quantity(), "spent field labour is not reusable");
    }

    @Test void coldWetLandMaintainsItsFoodPipelineAfterImmediateInventoryIsCovered() {
        var geometry = NaturalFirstFieldTest.world(new SurfaceClimate("test:slow-crop", 300, 200, true, false));
        var bootstrap = geometry.bootstrap(); var home = bootstrap.settlements().getFirst(); var rules = bootstrap.ruleset();
        var workers = home.residents().stream().map(value -> HumanPopulation.initialProfile(bootstrap, value, 0)).toList();
        var activity = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, home.id());
        var stockOwner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, home.id());
        var household = SettlementActivityState.fresh(activity, workers.stream().map(ResidentProfile::id).toList(), rules.residentLife());
        var stock = OwnedStockFixtures.fresh(stockOwner, FungibleResourceLedger.empty(), Map.of(activity, Set.of(ActorActivityKind.PRODUCTION)));
        var demand = HouseholdFoodDemand.calculate(rules, workers, household, stock, 0); assertTrue(demand.wheatMissing() > 0);
        var registration = new WorldRegistration(new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.WORLD_REGISTRATION, new SubjectId("world:root")), UUID.randomUUID(), bootstrap.seed(), "a".repeat(64));
        var fields = CultivationOwnerState.fresh(registration, home.id());
        var stores = geometry.inventory().containers().values().stream().filter(value -> ResourceStorageSelection.permits(value, home.id(), "minecraft:wheat",
                Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER))).map(value -> geometry.inventory().surfaces().get(value.id()).position()).toList();
        var input = FieldDevelopmentLand.Input.owned(geometry, fields.fields(), geometry.siteUses(), Map.of());
        var planning = new CultivationLandPlanning(input, fields, ResourceSiteKind.WHEAT_FIELD, demand.wheatMissing(), demand.wheatConsumption(), workers, SettlementDailySchedule.from(rules.residentLife()), stores);
        var selected = finish(planning);
        assertFalse(selected.fields().declarations().isEmpty()); assertTrue(selected.request().isPresent());
        var shortWork = new SettlementDailySchedule(rules.residentLife().dayTicks(), List.of(
                new SettlementDailySchedule.Segment(0, 1, SettlementDailySchedule.Window.WORK),
                new SettlementDailySchedule.Segment(1, rules.residentLife().dayTicks(), SettlementDailySchedule.Window.FREE)));
        var workload = staffing(bootstrap, shortWork, selected.fields(), home.id(), workers,
                Map.of(ResourceSiteKind.WHEAT_FIELD, demand.wheatMissing()), stores);
        assertTrue(workload.targetWorkers() > rules.labour().entries().get(ResidentWorkKind.AGRICULTURE).targetWorkers(),
                "admitted preparation exceeding the work calendar needs additional workers, independently of present tools");
        var ports = Map.of(ResourceSiteKind.WHEAT_FIELD, stores);
        var assessed = CultivationWorkload.assess(bootstrap, shortWork, selected.fields(), home.id(), workers,
                Map.of(ResourceSiteKind.WHEAT_FIELD, demand.wheatMissing()), ResidentWorkPermissions.none(), ports, Map.of());
        assertEquals(workload.targetWorkers(), assessed.potentialWorkers().size(),
                "equipment preparation must see the requested field workforce before permissions catch up");
        assertEquals(workload.targetWorkers(), assessed.equipmentNeeds().getFirst().concurrentUnits());
        assertTrue(FieldSupplyCapacity.read(bootstrap, home.id(), selected.fields(), assessed.potentialWorkers(), List.of(),
                ports, Map.of(), new SupplyPlanningWindow(96_000)).isEmpty(), "unprovided tool demand is not actual dated grain");
        var growing = selected.fields();
        for (var entry : selected.fields().cycles().entrySet()) growing = growing.replace(growing.site(entry.getKey()),
                ResourceFieldCycle.seeded(entry.getKey(), entry.getValue().layout(), entry.getValue().epoch()));
        assertEquals(0, staffing(bootstrap, shortWork, growing, home.id(), workers,
                Map.of(ResourceSiteKind.WHEAT_FIELD, demand.wheatMissing()), stores).targetWorkers(),
                "a large planted area waiting for biological growth cannot hire workers for nonexistent work");
        var nextHarvest = CultivationWorkload.assess(bootstrap, shortWork, growing, home.id(), workers,
                Map.of(ResourceSiteKind.WHEAT_FIELD, demand.wheatMissing()), ResidentWorkPermissions.none(), ports, Map.of());
        assertFalse(nextHarvest.equipmentNeeds().isEmpty(), "waiting for growth must not erase admitted tool renewal");
        assertTrue(nextHarvest.equipmentNeeds().getFirst().plannedWear() > 0);
        var mature = growing;
        for (var entry : growing.cycles().entrySet()) {
            var cycle = entry.getValue();
            for (int stage = 0; stage < ResourceSiteLifecycle.MATURE_STAGE; stage++) cycle = cycle.advanceGrowthStage();
            mature = mature.replace(mature.site(entry.getKey()), cycle);
        }
        var initial = CultivationWorkload.assess(bootstrap, shortWork, mature, home.id(), workers,
                Map.of(), ResidentWorkPermissions.none(), ports, Map.of());
        var refined = CultivationWorkload.assess(bootstrap, shortWork, mature, home.id(), workers,
                Map.of(ResourceSiteKind.WHEAT_FIELD, demand.wheatMissing()), ResidentWorkPermissions.none(), ports, Map.of());
        var holder = refined.potentialWorkers().stream().filter(person -> !initial.potentialWorkers().contains(person)).findFirst().orElseThrow();
        var definition = rules.tools().require("minecraft:wooden_hoe");
        var hoe = new ExactItemStack(new SubjectId("item:refined-field-hoe"), home.id(), definition.itemKind(), 1,
                new InventoryCustody.Actor(holder.id()), definition.pristine());
        var window = new SupplyPlanningWindow(96_000);
        assertTrue(FieldSupplyCapacity.read(bootstrap, home.id(), mature, initial.potentialWorkers(), List.of(hoe), ports, Map.of(), window).isEmpty());
        assertFalse(FieldSupplyCapacity.read(bootstrap, home.id(), mature, refined.potentialWorkers(), List.of(hoe), ports, Map.of(), window).isEmpty(),
                "refined equipment demand must also refresh dated capacity when an actual holder enters the candidate pool");
        var forecast = new FieldWorkForecast(bootstrap, SettlementDailySchedule.from(rules.residentLife()), workers, rules.fields().cultivationCrop(), stores);
        var cell = selected.fields().cycles().values().iterator().next().layout().cells().getFirst();
        var remote = bootstrap.settlements().getLast().structures().getFirst().anchor();
        var observed = geometry.navigationGeometry().observe(geometry.navigationGeometry().revision(),
                Map.of(remote, NavigationObservation.known(NavigationCell.AIR)));
        var otherTown = geometry.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(observed));
        assertFalse(KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, otherTown));
        assertTrue(planning.geometryInputsUnchanged(geometry, otherTown), "observing another town must not restart a completed local land validation");
        for (var fact : List.of(NavigationObservation.known(NavigationCell.SOLID), NavigationObservation.unavailable(NavigationObservation.Kind.WRITE_PENDING))) {
            var changed = observed.observe(observed.revision(), Map.of(cell.crop(), fact));
            var local = otherTown.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(changed));
            assertFalse(planning.geometryInputsUnchanged(geometry, local), "local obstacles and unknown writes both require a new validation");
        }
        long lead = forecast.lead(new FieldSupplyCapacity.Cell(cell.crop(), selected.fields().cycles().values().iterator().next().cell(cell.id()), true, rules.fields().cultivationCrop()));
        assertTrue(lead > rules.fields().cultivation().orElseThrow().stableDemandDays() * rules.residentLife().dayTicks(), "the fixture must exercise growth beyond the former wrong deadline");
        assertTrue(lead <= rules.goodsTrade().supplyPlanning().economics().orElseThrow().horizonDays() * rules.residentLife().dayTicks());
        assertTrue(selected.fields().cycles().values().stream().flatMap(cycle -> cycle.cellStates().values().stream()).allMatch(value -> value.crop() == ResourceFieldCycle.Crop.ABSENT && !value.accounted()),
                "a development decision owns bare land only, without free tilling, crops or harvested stock");
        var bread = new ResourceLot(new SubjectId("lot:covered-bread"), home.id(), FoodCatalog.BREAD, Math.toIntExact(demand.breadTarget()), "test:finite-food", List.of());
        var grain = new ResourceLot(new SubjectId("lot:covered-grain"), home.id(), "minecraft:wheat", Math.toIntExact(demand.wheatTarget()), "test:finite-food", List.of());
        var account = new CustodyAccount(new SubjectId("custody:covered-food"), new ResourceCustody.Container(new SubjectId("container:covered-food")),
                Map.of(bread.id(), bread.quantity(), grain.id(), grain.quantity()), Map.of());
        var supplied = OwnedStockFixtures.fresh(stockOwner, new FungibleResourceLedger(Map.of(bread.id(), bread, grain.id(), grain), Map.of(), Map.of(account.id(), account), Map.of()),
                Map.of(activity, Set.of(ActorActivityKind.PRODUCTION)));
        var covered = HouseholdFoodDemand.calculate(rules, workers, household, supplied, 0);
        assertEquals(0, covered.wheatMissing());
        assertTrue(covered.wheatConsumption().compareTo(Rate.ZERO) > 0);
        assertFalse(finish(new CultivationLandPlanning(input, fields, ResourceSiteKind.WHEAT_FIELD, covered.wheatMissing(), covered.wheatConsumption(), workers,
                SettlementDailySchedule.from(rules.residentLife()), stores)).fields().declarations().isEmpty(),
                "covered current food does not remove the population's continuing consumption during the next crop cycle");
        assertTrue(finish(new CultivationLandPlanning(input, fields, ResourceSiteKind.WHEAT_FIELD, 0, Rate.ZERO, workers,
                SettlementDailySchedule.from(rules.residentLife()), stores)).fields().declarations().isEmpty(),
                "a genuinely absent finite and recurring need must leave land alone");
    }
    @Test void textileDemandDevelopsCottonWithoutAnyFoodShortfallOrFreeCrop() {
        var geometry = NaturalFirstFieldTest.world(new SurfaceClimate("test:cotton", 300, 200, true, false));
        var bootstrap = geometry.bootstrap(); var home = bootstrap.settlements().getFirst(); var rules = bootstrap.ruleset();
        var workers = home.residents().stream().map(value -> HumanPopulation.initialProfile(bootstrap, value, 0)).toList();
        var registration = new WorldRegistration(new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.WORLD_REGISTRATION, new SubjectId("world:root")), UUID.randomUUID(), bootstrap.seed(), "a".repeat(64));
        var fields = CultivationOwnerState.fresh(registration, home.id());
        var stores = geometry.inventory().containers().values().stream().filter(value -> ResourceStorageSelection.permits(value, home.id(), "pale_mirror:cotton",
                Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER))).map(value -> geometry.inventory().surfaces().get(value.id()).position()).toList();
        var input = FieldDevelopmentLand.Input.owned(geometry, fields.fields(), geometry.siteUses(), Map.of());
        var selected = finish(new CultivationLandPlanning(input, fields, ResourceSiteKind.COTTON_FIELD, 8, Rate.ZERO, workers, SettlementDailySchedule.from(rules.residentLife()), stores));
        assertFalse(selected.fields().declarations().isEmpty());
        assertTrue(selected.fields().declarations().values().stream().allMatch(value -> value.kind() == ResourceSiteKind.COTTON_FIELD));
        assertTrue(selected.fields().cycles().values().stream().flatMap(value -> value.cellStates().values().stream()).allMatch(value -> value.crop() == ResourceFieldCycle.Crop.ABSENT && !value.accounted()));
        assertTrue(finish(new CultivationLandPlanning(input, fields, ResourceSiteKind.COTTON_FIELD, 0, Rate.ZERO, workers, SettlementDailySchedule.from(rules.residentLife()), stores)).fields().declarations().isEmpty());
    }
    private static CultivationLandPlanning.Result finish(CultivationLandPlanning plan) {
        for (int portion = 0; portion < 8192; portion++) { var ready = plan.advance(128); if (ready.isPresent()) return ready.orElseThrow(); }
        throw new AssertionError("bounded portable survey did not finish");
    }
}
