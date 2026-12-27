package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockVolume;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.tooling.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import io.farfrontier.palemirror.frontier.v3.worldgen.WorldTerrainSurvey;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Actual mixed-source tool coverage, not native mining or manufactured stock. */
class MiningToolRenewalTest {
    static final FrontierBootstrap BOOTSTRAP = FrontierBootstrapper.create(new WorldId("test:mining-renewal"), 140);
    static final FrontierRuleset RULES = FrontierRulesets.installed("frontier-v3-natural-resources-r41");
    static final SubjectId HOME = BOOTSTRAP.settlements().getFirst().id();
    static final List<ResidentProfile> LIVING = BOOTSTRAP.settlements().getFirst().residents().stream()
            .map(value -> HumanPopulation.initialProfile(BOOTSTRAP, value, 0)).toList();
    @Test void independentMaterialsCannotEachSpendTheWholeMiningCrew() {
        var materials = RULES.extraction().nativeSources().orElseThrow().materials();
        var selected = List.of(RULES.extraction().source(),
                materials.stream().filter(value -> value.before().kind().equals("minecraft:coal_ore")).findFirst().orElseThrow(),
                materials.stream().filter(value -> value.before().kind().equals("minecraft:iron_ore")).findFirst().orElseThrow());
        var sources = new HashMap<SubjectId, ExtractionOwnerState.Source>();
        for (int n = 0; n < selected.size(); n++) {
            var material = selected.get(n); var origin = new BlockPosition(n * 32, 64, 0);
            var standing = new SurfaceAnchor(origin.offset(-1, 0, 0));
            var areaId = new SubjectId("area:independent-" + n); var id = new SubjectId("mine:independent-" + n);
            var layout = ExtractionLayout.surveyed(List.of(new ExtractionLayout.Cell(1, origin, standing, material, Set.of())),
                    List.of(standing), standing, Map.of(standing.support(), RULES.extraction().source().before()));
            var target = new NativeMineralTarget(areaId, material.id(), origin, FacilityFacing.WEST, standing);
            var site = new ExtractionSite(id, HOME, layout, Set.of(), new ExtractionOrigin.Surveyed(WorldTerrainSurvey.Producer.NATIVE_GENERATOR,
                    BOOTSTRAP.worldId(), "a".repeat(64), target));
            var area = new SiteUseState.Area(areaId, SiteUseState.Kind.EXTRACTION,
                    new BlockVolume(origin.offset(-16, -4, -16), origin.offset(15, 16, 15)), Set.of(HOME));
            sources.put(id, new ExtractionOwnerState.Source(ExtractionDeposit.initial(site, Set.of(1L)),
                    new SiteUseState.Operation(SiteUseState.Kind.EXTRACTION, id), Map.of(areaId, area),
                    Set.of(new SiteUseState.Grant(areaId, SiteUseState.Kind.EXTRACTION, HOME, n + 1)), Optional.empty()));
        }
        var state = new ExtractionOwnerState(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.EXTRACTION, HOME),
                0, sources, Optional.empty(), 0, 0, Map.of());
        for (int workers : List.of(1, 3)) {
            var labour = new TreeMap<String, Long>();
            for (int n = 0; n < workers; n++) labour.put("worker:" + n, 10_000L);
            var processes = OwnedMiningWork.capacity(RULES, state, labour,
                    cell -> 10_000 - RULES.workCatalog().require(cell.definition().before().kind(), WorkOperation.EXTRACT).workUnits(),
                    tool -> 0, healthyTools(), 0).processes();
            assertEquals(3, processes.size(), "all three distinct work fronts are available alternatives");
            var stock = new TreeMap<String, Long>(); var prices = new TreeMap<String, Long>();
            processes.forEach(process -> { stock.put(process.product(), 0L); prices.put(process.product(), 1L); });
            var planner = new ProductionChainAllocation(processes, stock, Map.of(), labour, Map.of(), prices);
            var roots = processes.stream().map(process -> new ProductionChainAllocation.Request(process.product(),
                    process.outputPerBatch(), 10_000, Set.of(process.id()), 0)).toList();
            var programme = planner.allocateAll(roots);
            assertEquals(workers == 1 ? 1 : 2, programme.next().plannedProcesses().stream()
                    .mapToLong(ProductionChainAllocation.PlannedProcess::batches).sum(),
                    "three full-shift outputs cannot fit two extraction posts; an absent second worker cannot be invented");
        }
    }
    static ExtractionOwnerState mines(int count) { return mines(count, false); }
    static ExtractionOwnerState mines(int count, boolean fuel) { return mines(count, fuel, 1); }
    static ExtractionOwnerState mines(int count, boolean fuel, int outputQuantity) {
        return mines(BOOTSTRAP, count, fuel, outputQuantity);
    }
    static ExtractionOwnerState mines(FrontierBootstrap world, int count, boolean fuel, int outputQuantity) {
        var materials = RULES.extraction().nativeSources().orElseThrow().materials();
        var stone = RULES.extraction().source();
        var dirt = materials.stream().filter(value -> value.before().kind().equals("minecraft:dirt")).findFirst().orElseThrow();
        var iron = materials.stream().filter(value -> value.before().kind().equals("minecraft:iron_ore")).findFirst().orElseThrow();
        var coal = materials.stream().filter(value -> value.before().kind().equals("minecraft:coal_ore")).findFirst().orElseThrow();
        var sources = new HashMap<SubjectId, ExtractionOwnerState.Source>();
        for (int n = 0; n < count; n++) {
            var areaId = new SubjectId("area:mine-" + n); var id = new SubjectId("mine:renewal-" + n);
            var origin = new BlockPosition(n * 32, 64, 0); var standing = new SurfaceAnchor(origin.offset(-1, 0, 0));
            var material = fuel ? coal : iron;
            if (outputQuantity != 1) material = new BlockExtraction.Definition(material.id(), material.before(), material.after(),
                    material.toolRequirement(), material.lootTable(), List.of(new BlockExtraction.Output(material.coldOutput().getFirst().itemKind(), outputQuantity)), material.outputPolicy());
            var cuts = new ArrayList<>(List.of(new ExtractionLayout.Cell(1, origin.offset(0, 2, 0), standing, stone, Set.of()),
                    new ExtractionLayout.Cell(2, origin.offset(0, 1, 0), standing, dirt, Set.of(1L)),
                    new ExtractionLayout.Cell(3, origin, standing, material, Set.of(2L))));
            if (fuel) cuts.add(new ExtractionLayout.Cell(4, standing.support().offset(0, 1, 1), standing, iron, Set.of()));
            var layout = ExtractionLayout.surveyed(cuts, List.of(standing), standing, Map.of(standing.support(), stone.before()));
            var target = new NativeMineralTarget(areaId, material.id(), origin, FacilityFacing.WEST, standing);
            var site = new ExtractionSite(id, HOME, layout, Set.of(), new ExtractionOrigin.Surveyed(WorldTerrainSurvey.Producer.NATIVE_GENERATOR,
                    world.worldId(), "a".repeat(64), target));
            var area = new SiteUseState.Area(areaId, SiteUseState.Kind.EXTRACTION,
                    new BlockVolume(origin.offset(-16, -4, -16), origin.offset(15, 16, 15)), Set.of(HOME));
            sources.put(id, new ExtractionOwnerState.Source(ExtractionDeposit.initial(site, cuts.stream().map(ExtractionLayout.Cell::id).collect(java.util.stream.Collectors.toSet())),
                    new SiteUseState.Operation(SiteUseState.Kind.EXTRACTION, id), Map.of(areaId, area),
                    Set.of(new SiteUseState.Grant(areaId, SiteUseState.Kind.EXTRACTION, HOME, n + 1)), Optional.empty()));
        }
        return new ExtractionOwnerState(new CanonicalOwnerId(world.worldId(), CanonicalOwnerId.Kind.EXTRACTION, HOME), 0, sources, Optional.empty(), 0, 0, Map.of());
    }
    private static EquipmentStockProjection.Unit tool(String id, String kind, int usableWear) {
        var definition = RULES.tools().require("minecraft:" + kind);
        return new EquipmentStockProjection.Unit(new SubjectId("item:" + id), definition.itemKind(),
                new ItemCondition(definition.durability(), definition.durability() - definition.maintenanceReserve() - usableWear));
    }
    static ExactItemStack exactTool(String id, String kind, int usableWear) {
        var unit = tool(id, kind, usableWear);
        return new ExactItemStack(unit.id(), HOME, unit.kind(), 1,
                new InventoryCustody.ContainerSlot(new SubjectId("container:mining-tools"), 0), unit.condition());
    }
    static List<ExactItemStack> healthyTools() {
        return List.of(exactTool("pick", "stone_pickaxe", 100), exactTool("shovel", "stone_shovel", 100));
    }
    private static List<EquipmentDemand> demands(int sources) {
        return OwnedMiningEquipmentDemand.read(RULES, mines(sources), LIVING, Map.of("minecraft:raw_iron", 2L));
    }
    @Test void forecastAndWorkerChooseTheCheaperCoalProjectEvenWhenItsIdSortsLast() {
        var initial = mines(2, true); var sources = new HashMap<>(initial.sources());
        var cheapId = new SubjectId("mine:renewal-1"); var original = sources.get(cheapId);
        var opened = original.deposit().extracted(1, 1, "test:already-cleared-stone").extracted(2, 1, "test:already-cleared-soil");
        sources.put(cheapId, new ExtractionOwnerState.Source(opened, original.operation(), original.areas(), original.grants(), original.surface()));
        var state = new ExtractionOwnerState(initial.owner(), 1, sources, Optional.empty(), 0, 0, Map.of());
        var forecast = OwnedMiningWork.capacity(RULES, state, Map.of("worker", 100_000L), cell -> 0, requirement -> 0, healthyTools(), 0)
                .processes().stream().filter(process -> process.product().equals("minecraft:coal")).findFirst().orElseThrow();
        long coalWork = RULES.workCatalog().require("minecraft:coal_ore", WorkOperation.EXTRACT).workUnits();
        assertEquals(coalWork, forecast.firstOutputDelayTicks());
        var candidates = OwnedMiningWork.candidates(RULES, state, Map.of("minecraft:coal", 1L), cell -> 0, healthyTools());
        assertEquals(cheapId, candidates.getFirst().source().deposit().site().id(),
                "the execution must use the ready project that justified the forecast, not start clearing the first source ID");
        assertEquals(3L, candidates.getFirst().cell().id());
        assertEquals(coalWork, candidates.getFirst().projectWorkTicks());
        assertEquals(3L, candidates.getFirst().targetCell());
        var cursor = new OwnedMiningWork.CandidateSelection(RULES, state, Map.of("minecraft:coal", 1L), cell -> 0, healthyTools());
        Optional<List<OwnedMiningWork.Candidate>> resumed = Optional.empty();
        try (var grant = io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.bind(() -> false)) {
            assertTrue(cursor.advance().isEmpty(), "ordering may yield before reaching the later, cheaper source");
            for (int turn = 0; turn < 16 && resumed.isEmpty(); turn++) resumed = cursor.advance();
        }
        assertEquals(candidates, resumed.orElseThrow(), "a yield cannot lose the later cheap project or finalize a partial ordering");
        sources.put(cheapId, new ExtractionOwnerState.Source(opened.extracted(3, 1, "test:coal-taken"),
                original.operation(), original.areas(), original.grants(), original.surface()));
        var depleted = new ExtractionOwnerState(initial.owner(), 2, sources, Optional.empty(), 0, 0, Map.of());
        var next = OwnedMiningWork.candidates(RULES, depleted, Map.of("minecraft:coal", 1L), cell -> 0, healthyTools()).getFirst();
        assertEquals(new SubjectId("mine:renewal-0"), next.source().deposit().site().id());
        assertEquals(1L, next.cell().id(), "when the cheap ore is depleted the other project's clearing must precede its coal");
        assertTrue(next.projectWorkTicks() > coalWork);
    }
    @Test void oreReleaseWaitsForWorkingTimeWithoutChargingRestAsLabourOrWear() {
        var state = mines(1, true); var labour = Map.of("worker", 100_000L); var tools = healthyTools();
        var calendar = SettlementDailySchedule.from(RULES.residentLife());
        var initial = OwnedMiningWork.capacity(RULES, state, labour, cell -> 0, tool -> 0, tools, 0).processes();
        for (long tick : List.of((long) RULES.residentLife().workTicks() - 1, (long) RULES.residentLife().workTicks() + 1)) {
            var dated = OwnedMiningWork.capacity(RULES, state, labour, cell -> 0, tool -> 0, tools, tick).processes();
            for (var source : initial) {
                var current = dated.stream().filter(value -> value.id().equals(source.id())).findFirst().orElseThrow();
                long first = current.releases().getFirst().afterTicks();
                assertEquals(0, current.recipesAvailableBy(calendar.nextWindowBoundaryAfter(RULES.residentLife().workTicks()) - tick - 1),
                        "a release cannot jump the non-working interval even when the cut began just before it");
                assertTrue(first > source.releases().getFirst().afterTicks());
                assertEquals(source.labourLimits(), current.labourLimits(), "waiting uses no worker budget");
                assertEquals(source.finite(), current.finite(), "waiting uses no tool wear");
                assertEquals(source.maximumBatches(), current.maximumBatches());
            }
        }
    }
    @Test void workerCannotSpendTheLastPickWearOnAnUnfinishableCheaperOpening() {
        var initial = mines(2, true); var sources = new HashMap<>(initial.sources());
        var readyId = new SubjectId("mine:renewal-1"); var original = sources.get(readyId);
        var opened = original.deposit().extracted(1, 1, "test:stone-open").extracted(2, 1, "test:soil-open");
        sources.put(readyId, new ExtractionOwnerState.Source(opened, original.operation(), original.areas(), original.grants(), original.surface()));
        var state = new ExtractionOwnerState(initial.owner(), 1, sources, Optional.empty(), 0, 0, Map.of());
        var tools = List.of(exactTool("last-pick", "stone_pickaxe", 1), exactTool("shovel", "stone_shovel", 100));
        java.util.function.ToLongFunction<ExtractionLayout.Cell> travel = cell -> cell.workstation().x() > 0 ? 10_000 : 0;
        var forecast = OwnedMiningWork.capacity(RULES, state, Map.of("worker", 100_000L), travel, requirement -> 0, tools, 0)
                .processes().stream().filter(process -> process.product().equals("minecraft:coal")).findFirst().orElseThrow();
        assertEquals(1, forecast.maximumBatches());
        var first = OwnedMiningWork.candidates(RULES, state, Map.of("minecraft:coal", 1L), travel, tools).getFirst();
        assertEquals(readyId, first.source().deposit().site().id(), "a serviceable clearing cut is not a finishable coal project");
        assertEquals(3L, first.cell().id());
        assertEquals(forecast.firstOutputDelayTicks(), first.projectWorkTicks());
    }
    @Test void aToolThatCanCutStoneCannotAlsoPromiseTheCoalBehindItWithoutRemainingWear() {
        var tools = List.of(exactTool("pick", "stone_pickaxe", 1), exactTool("shovel", "stone_shovel", 100));
        var forecast = OwnedMiningWork.capacity(RULES, mines(1, true), Map.of("worker", 100_000L), c -> 0, t -> 0, tools, 0);
        assertTrue(forecast.processes().stream().noneMatch(process -> process.product().equals("minecraft:coal")),
                "a serviceable first cut is not capacity for the complete opening and ore");
    }
    @Test void threeWearTwoOreCutsCannotUseTwoThreeWearFragmentsAsSixInterchangeableUnits() {
        var initial = mines(3); var sources = new HashMap<SubjectId, ExtractionOwnerState.Source>();
        initial.sources().forEach((id, source) -> sources.put(id, new ExtractionOwnerState.Source(
                source.deposit().extracted(1, 1, "test:opened-stone").extracted(2, 1, "test:opened-soil"),
                source.operation(), source.areas(), source.grants(), source.surface())));
        var opened = new ExtractionOwnerState(initial.owner(), 1, sources, Optional.empty(), 0, 0, Map.of());
        var forecast = OwnedMiningWork.capacity(RULES, opened, Map.of("worker", 100_000L), c -> 0, t -> 0,
                List.of(exactTool("pick-a", "stone_pickaxe", 3), exactTool("pick-b", "stone_pickaxe", 3)), 0);
        assertEquals(2, forecast.processes().stream().filter(p -> p.product().equals("minecraft:raw_iron"))
                .mapToInt(p -> p.maximumBatches()).sum());
        assertTrue(initial.sources().values().stream().allMatch(source -> source.deposit().cells().values().stream()
                .allMatch(cell -> cell.disposition() == ExtractionDeposit.Disposition.PRESENT)));
    }
    @Test void anUnfinishableOpeningDoesNotSpendThePickBeforeALaterFeasibleOre() {
        var initial = mines(1, true); var original = initial.sources().values().iterator().next(); var site = original.deposit().site();
        var cells = new ArrayList<>(site.layout().cells());
        var coal = cells.get(2);
        cells.add(new ExtractionLayout.Cell(5, coal.workstation().support().offset(0, 1, -1), coal.workstation(), coal.definition(), Set.of()));
        var layout = ExtractionLayout.surveyed(cells, site.layout().accessSurfaces(), site.layout().entrance(), site.layout().terrainSupports());
        var extended = new ExtractionSite(site.id(), HOME, layout, site.mineralDeposits(), site.origin());
        var deposit = ExtractionDeposit.initial(extended, Set.of(1L, 2L, 3L, 4L, 5L));
        var source = new ExtractionOwnerState.Source(deposit, original.operation(), original.areas(), original.grants(), original.surface());
        var owner = new ExtractionOwnerState(initial.owner(), 1, Map.of(site.id(), source), Optional.empty(), 0, 0, Map.of());
        var forecast = OwnedMiningWork.capacity(RULES, owner, Map.of("worker", 100_000L), cell -> cell.id() == 5 ? 10_000 : 0, t -> 0,
                List.of(exactTool("pick", "stone_pickaxe", 1), exactTool("shovel", "stone_shovel", 100)), 0);
        assertEquals(1, forecast.processes().stream().filter(p -> p.product().equals("minecraft:coal")).mapToInt(p -> p.maximumBatches()).sum(),
                "after rejecting the cheaper opening, the intact pick must still cover the exposed ore");
    }
    @Test void coalAndIronCannotBothSpendTheSameExactPickEvenWhenEachSourceFitsAlone() {
        var tools = List.of(exactTool("pick", "stone_pickaxe", 2), exactTool("shovel", "stone_shovel", 100));
        var labour = Map.of("worker", 100_000L);
        var processes = OwnedMiningWork.capacity(RULES, mines(1, true), labour, c -> 0, t -> 0, tools, 0).processes();
        var coal = processes.stream().filter(p -> p.product().equals("minecraft:coal")).findFirst().orElseThrow();
        var iron = processes.stream().filter(p -> p.product().equals("minecraft:raw_iron")).findFirst().orElseThrow();
        var allocation = new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation(List.of(coal, iron),
                Map.of("minecraft:coal", 0L, "minecraft:raw_iron", 0L), Map.of(), labour, Map.of(),
                Map.of("minecraft:coal", 1L, "minecraft:raw_iron", 1L));
        var first = allocation.allocateNewOutput("minecraft:coal", 1, 100_000, Set.of(coal.id()));
        assertEquals(1, first.quantity());
        assertEquals(0, first.next().allocateNewOutput("minecraft:raw_iron", 1, 100_000, Set.of(iron.id())).quantity());
        assertEquals(1, allocation.allocateNewOutput("minecraft:raw_iron", 1, 100_000, Set.of(iron.id())).quantity(),
                "a hypothetical allocation must not mutate its original branch");
    }
    @Test void prospectiveExtensionCountsOnlyNewOreAndKeepsPriorDepletion() {
        var before = mines(1, true); var original = before.sources().values().iterator().next();
        var depleted = original.deposit().extracted(1, 1, "test:completed-stone-cut");
        var retained = new ExtractionOwnerState.Source(depleted, original.operation(), original.areas(), original.grants(), Optional.empty());
        var current = new ExtractionOwnerState(before.owner(), 1, Map.of(depleted.site().id(), retained), Optional.empty(), 0, 0, Map.of());
        var standing = depleted.site().layout().entrance();
        var source = standing.support().offset(0, 1, -1);
        var coal = RULES.extraction().definitions().stream().filter(d -> d.before().kind().equals("minecraft:coal_ore")).findFirst().orElseThrow();
        var addition = ExtractionLayout.surveyed(List.of(new ExtractionLayout.Cell(1, source, standing, coal, Set.of())),
                List.of(standing), standing, depleted.site().layout().terrainSupports());
        var area = original.areas().keySet().iterator().next();
        var opening = new NativeMiningBlueprint.Plan(addition, Set.of(area));
        var layout = NativeMiningBlueprint.append(depleted.site().layout(), addition);
        var site = new ExtractionSite(depleted.site().id(), HOME, layout, depleted.site().mineralDeposits(), depleted.site().origin());
        var proposal = new ExtractionOwnerState.Pending(site, original.operation(), original.areas(), Optional.of(retained));
        var target = new NativeMineralTarget(area, coal.id(), source, FacilityFacing.SOUTH, standing);
        var opportunity = new MiningSourceOpportunity("minecraft:coal", target, opening, proposal, current.sourceDeclarations(), 1000);
        assertTrue(current.permitsOpening(addition));
        assertFalse(current.permitsOpening(depleted.site().layout()), "the same declared ore cannot be offered by a second project");
        var projected = opportunity.projected(current);
        assertEquals(ExtractionDeposit.Disposition.EXTRACTED, projected.cells().get(1L).disposition());
        var forecast = OwnedMiningWork.opportunityCapacity(RULES, current, opportunity, Map.of("worker", 100_000L), c -> 0, t -> 0, healthyTools(), 0);
        assertEquals(1, forecast.processes().size());
        assertEquals(1, forecast.processes().getFirst().maximumBatches(), "the old coal is already accounted for by the admitted source");
        assertEquals(depleted, current.sources().get(site.id()).deposit(), "a hypothetical extension cannot change the owner");
        var tools = List.of(exactTool("pick", "stone_pickaxe", 1), exactTool("shovel", "stone_shovel", 100));
        var known = OwnedMiningWork.capacity(RULES, current, Map.of("worker", 100_000L), c -> 0, t -> 0, tools, 0)
                .processes().stream().filter(p -> p.product().equals("minecraft:coal")).findFirst().orElseThrow();
        var prospective = OwnedMiningWork.opportunityCapacity(RULES, current, opportunity, Map.of("worker", 100_000L), c -> 0, t -> 0, tools, 0)
                .processes().getFirst();
        var allocation = new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation(List.of(known, prospective),
                Map.of("minecraft:coal", 0L), Map.of(), Map.of("worker", 100_000L), Map.of(), Map.of("minecraft:coal", 1L));
        var first = allocation.allocateNewOutput("minecraft:coal", 1, 100_000, Set.of(known.id()));
        assertEquals(1, first.quantity());
        assertEquals(0, first.next().allocateNewOutput("minecraft:coal", 1, 100_000, Set.of(prospective.id())).quantity(),
                "an admission token must not replace the opportunity's tool-wear requirement");
    }

    @Test void datedOutputChargesTheSharedOpeningOnceAndRetainsItsLabour() {
        var before = mines(1, true);
        var original = before.sources().values().iterator().next();
        var prior = original.deposit().site();
        var cells = new ArrayList<>(prior.layout().cells());
        var coal = RULES.extraction().definitions().stream()
                .filter(d -> d.before().kind().equals("minecraft:coal_ore")).findFirst().orElseThrow();
        var face = cells.get(2);
        cells.add(new ExtractionLayout.Cell(5, face.workstation().support().offset(0, 1, -1), face.workstation(), coal, Set.of(3L)));
        var layout = ExtractionLayout.surveyed(cells, prior.layout().accessSurfaces(),
                prior.layout().entrance(), prior.layout().terrainSupports());
        var site = new ExtractionSite(prior.id(), HOME, layout, prior.mineralDeposits(), prior.origin());
        var deposit = ExtractionDeposit.initial(site, Set.of(1L, 2L, 3L, 4L, 5L));
        var source = new ExtractionOwnerState.Source(deposit, original.operation(), original.areas(), original.grants(), Optional.empty());
        var state = new ExtractionOwnerState(before.owner(), 0, Map.of(site.id(), source), Optional.empty(), 0, 0, Map.of());
        var process = OwnedMiningWork.capacity(RULES, state, Map.of("worker", 100_000L), cell -> 0, requirement -> 1, healthyTools(), 0)
                .processes().stream().filter(v -> v.product().equals("minecraft:coal")).findFirst().orElseThrow();
        long opening = List.of(1L, 2L, 3L).stream().map(layout::require)
                .mapToLong(c -> RULES.workCatalog().require(c.definition().before().kind(), WorkOperation.EXTRACT).workUnits()).sum();
        long second = opening + RULES.workCatalog().require("minecraft:coal_ore", WorkOperation.EXTRACT).workUnits();
        assertEquals(0, process.recipesAvailableBy(second - 1), "output remains in custody until the contact visit is finished");
        assertEquals(2, process.recipesAvailableBy(second), "the second output must not wait for a second excavation of the opening");
        assertEquals(second, process.labourTicks(1), "even one delivered output must pay the complete contact visit");
        assertEquals(second, process.labourTicks(2));
        var worn = OwnedMiningWork.capacity(RULES, state, Map.of("worker", 100_000L), cell -> 0, requirement -> 1,
                List.of(exactTool("pick", "stone_pickaxe", 2), exactTool("shovel", "stone_shovel", 100)), 0)
                .processes().stream().filter(v -> v.product().equals("minecraft:coal")).findFirst().orElseThrow();
        assertEquals(1, worn.recipesAvailableBy(opening), "a worn-out tool releases its actual positive prefix");
        assertEquals(1, worn.maximumBatches());
        assertTrue(before.sources().values().iterator().next().deposit().cells().values().stream()
                .allMatch(c -> c.disposition() == ExtractionDeposit.Disposition.PRESENT), "forecast cannot excavate");
    }

    @Test void oneHealthyPickAndShovelCoverSequentialStoneSoilAndIronInOneSource() {
        var demands = demands(1);
        assertTrue(EquipmentStockProjection.deficits(RULES.tools(), List.of(tool("pick", "stone_pickaxe", 100), tool("shovel", "stone_shovel", 100)), demands).isEmpty(),
                "the same pick handles stone then iron; one source cannot employ two miners at once");
        assertEquals(4, demands.stream().mapToLong(EquipmentDemand::plannedWear).sum(), "actual operation wear remains one stone + one soil + two iron");
        assertTrue(OwnedMiningEquipmentDemand.read(RULES, mines(1), LIVING, Map.of()).isEmpty(), "covered materials do not order idle mining equipment");
    }
    @Test void coalBehindTwoCutsRequestsOnlyTheRelatedEquipmentAndReadyWork() {
        var state = mines(1, true);
        var source = state.sources().values().iterator().next(); var deposit = source.deposit();
        var coal = Map.of("minecraft:coal", 1L);
        var labour = Map.of(LIVING.getFirst().id().value(), 2_000L);
        assertEquals(List.of(1L, 4L), deposit.available(Set.of()).stream().map(ExtractionLayout.Cell::id).toList());
        var capacity = OwnedMiningWork.capacity(RULES, state, labour, cell -> 0, requirement -> 0, healthyTools(), 0).processes().stream()
                .filter(process -> process.product().equals("minecraft:coal")).findFirst().orElseThrow();
        long opening = List.of(1L, 2L, 3L).stream().map(deposit.site().layout()::require).mapToLong(cell ->
                RULES.workCatalog().require(cell.definition().before().kind(), WorkOperation.EXTRACT).workUnits()).sum();
        assertEquals(0, capacity.recipesAvailableBy(opening - 1));
        assertEquals(1, capacity.recipesAvailableBy(opening));
        assertEquals(List.of(1L), OwnedMiningWork.candidates(RULES, state, coal, cell -> 0, healthyTools()).stream().map(value -> value.cell().id()).toList());
        long expectedWear = List.of(1L, 2L, 3L).stream().map(deposit.site().layout()::require)
                .mapToLong(cell -> cell.definition().toolRequirement().wear()).sum();
        assertEquals(expectedWear, OwnedMiningEquipmentDemand.read(RULES, state, LIVING, coal).stream().mapToLong(EquipmentDemand::plannedWear).sum());

        var closed = ExtractionDeposit.initial(deposit.site(), Set.of(1L, 3L, 4L));
        var blocked = deposit.observe(2, 1, new BlockExtraction.Block("minecraft:bedrock", Map.of()));
        for (var unavailable : List.of(closed, blocked)) {
            var unavailableSource = new ExtractionOwnerState.Source(unavailable, source.operation(), source.areas(), source.grants(), Optional.empty());
            var unavailableState = new ExtractionOwnerState(state.owner(), 1, Map.of(deposit.site().id(), unavailableSource), Optional.empty(), 0, 0, Map.of());
            var forecast = OwnedMiningWork.capacity(RULES, unavailableState, labour, cell -> 0, requirement -> 0, healthyTools(), 0)
                    .processes().stream().anyMatch(process -> process.product().equals("minecraft:coal"));
            assertEquals(unavailable == closed, forecast, "known undeveloped work can be planned, a bedrock substitution cannot");
            if (unavailable == closed) {
                assertFalse(unavailable.remainingWork(3).isEmpty());
                assertTrue(unavailable.remainingCuts(3).isEmpty(), "future work grants no current extraction admission");
            }
            assertTrue(OwnedMiningWork.candidates(RULES, unavailableState, coal, cell -> 0, healthyTools()).isEmpty());
        }
    }
    @Test void onePickOpensSoilOverCoalWhenAToolExchangeCostsMoreThanSlowDigging() {
        var state = mines(1, true);
        var labour = Map.of(LIVING.getFirst().id().value(), 200_000L);
        var digging = GrayboxToolProduction.pickaxeDigging(RULES, "test-pickaxe-digging");
        assertNotEquals(RULES.contentSha256(), digging.contentSha256(), "a pinned world never gains the new tool rule silently");
        assertTrue(EquipmentStockProjection.deficits(digging.tools(), List.of(tool("pick", "stone_pickaxe", 100), tool("shovel", "stone_shovel", 100)), demands(1)).isEmpty(),
                "a makeshift digger must not be counted as the shovel and then missed as the pick");
        var pickOnly = OwnedMiningWork.capacity(digging, state, labour, cell -> 0, requirement -> 0, List.of(exactTool("pick", "stone_pickaxe", 100)), LIVING, 0);
        assertTrue(pickOnly.processes().stream().anyMatch(process -> process.product().equals("minecraft:coal")), "a pick can open the soil itself");
        var rates = new ArrayList<Integer>();
        for (long journey : List.of(0L, 5_000L)) {
            var quote = OwnedMiningWork.capacity(digging, state, labour, cell -> journey, requirement -> 0, healthyTools(), LIVING, 0)
                    .witnesses().values().stream().filter(value -> value.item().equals("minecraft:coal")).findFirst().orElseThrow();
            var soil = quote.cuts().values().stream().filter(cut -> cut.material().toolRequirement().ability().equals(ToolAbilities.DIG)).findFirst().orElseThrow();
            var tools = quote.cuts().values().stream().map(MiningProductionWitness.Cut::tool).collect(java.util.stream.Collectors.toSet());
            assertEquals(journey == 0 ? 2 : 1, tools.size(), "a long walk is saved by carrying one tool; a free exchange keeps the faster shovel");
            rates.add(soil.minimumRate());
        }
        assertEquals(4, rates.getFirst() / rates.getLast(), "the quote pays for the slower digging it selected");
    }
    /** Six server towns gave up on coal behind twenty cuts: a walk home for each of them put the first piece
     * beyond the four planned days. */
    @Test void aDistantOpeningCostsOneWalkAndNotOneForEveryBlock() {
        var state = mines(1, true);
        long journey = 30_000;
        var first = new HashMap<String, Long>();
        for (var profile : List.of("r14", "r15")) {
            var rules = FrontierRulesets.installed("frontier-v3-natural-solo-30-" + profile);
            var capacity = OwnedMiningWork.capacity(rules, state, Map.of(LIVING.getFirst().id().value(), 48_000L), cell -> journey, requirement -> 0,
                    List.of(exactTool("pick", "stone_pickaxe", 100)), LIVING, 0);
            var quote = capacity.witnesses().values().stream().filter(value -> value.item().equals("minecraft:coal")).findFirst().orElseThrow();
            assertEquals(3, quote.cuts().size());
            var walks = quote.cuts().values().stream().map(MiningProductionWitness.Cut::travelTicks).sorted().toList();
            assertEquals(journey, walks.getLast(), "somebody still has to go there and back");
            first.put(profile, walks.stream().mapToLong(Long::longValue).sum());
            assertEquals(profile.equals("r15"), capacity.processes().stream().filter(value -> value.product().equals("minecraft:coal"))
                    .anyMatch(value -> value.recipesAvailableBy(96_000) > 0), "only one walk brings the coal within the planned days");
        }
        assertEquals(3 * journey, first.get("r14"));
        assertTrue(first.get("r15") < journey + 200, () -> "from block to block the miner only steps: " + first);
    }
    @Test void aMissingPrerequisiteToolKeepsCoalOutOfExecutableProductionAdvice() {
        var state = mines(1, true);
        var labour = Map.of(LIVING.getFirst().id().value(), 2_000L);
        var pick = RULES.tools().require("minecraft:stone_pickaxe");
        var shovel = RULES.tools().require("minecraft:stone_shovel");
        var missingShovel = OwnedMiningWork.capacity(RULES, state, labour, cell -> 0, requirement -> 0, List.of(exactTool("pick", "stone_pickaxe", 100)), 0);
        assertTrue(missingShovel.processes().stream().noneMatch(process -> process.product().equals("minecraft:coal")));
        assertTrue(missingShovel.processes().stream().anyMatch(process -> process.product().equals("minecraft:raw_iron")),
                "independent exposed ore remains a local option");
        var equipped = OwnedMiningWork.capacity(RULES, state, labour, cell -> 0, requirement -> 0,
                healthyTools(), 0);
        assertTrue(equipped.processes().stream().anyMatch(process -> process.product().equals("minecraft:coal")));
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
