package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockVolume;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class OwnedForestrySupplyCapacityTest {
    private static final FrontierRuleset RULES = FrontierRulesets.installed("frontier-v3-natural-resources-r41");
    private static final FrontierBootstrap BOOT = FrontierBootstrapper.create(new WorldId("test:forest-capacity"), 140);
    private static final SubjectId HOME = BOOT.settlements().getFirst().id();
    private static final BlockPosition ORIGIN = new BlockPosition(0, 64, 0);
    private static final SupplyPlanningWindow WINDOW = new SupplyPlanningWindow(RULES.residentLife().dayTicks() * 4L);
    private static final ResidentProfile PERSON = HumanPopulation.initialProfile(BOOT, BOOT.settlements().getFirst().residents().getFirst(), 0);
    private record Tree(int x, int z, int logs, String species) { }
    private static ForestryOwnerState forest(Tree... declarations) {
        var sources = new HashMap<TreeId, ForestryOwnerState.Source>();
        for (int n = 0; n < declarations.length; n++) {
            var value = declarations[n]; var origin = new BlockPosition(value.x(), 64, value.z());
            var logs = new HashMap<BlockPosition, BlockExtraction.Block>();
            for (int y = 0; y < value.logs(); y++) logs.put(origin.offset(0, y, 0), new BlockExtraction.Block(value.species() + "_log", Map.of("axis", "y")));
            var tree = new TreeDescriptor(new TreeId(new UUID(0, n + 1)), 1, value.species(), value.species(), origin, TreeBlocks.capture(origin, logs));
            var id = new SubjectId("area:forest-capacity-" + n);
            var area = new SiteUseState.Area(id, SiteUseState.Kind.FORESTRY, new BlockVolume(origin, origin.offset(1, 16, 1)), Set.of(HOME));
            sources.put(tree.id(), new ForestryOwnerState.Source(ForestTree.initial(tree), new SiteUseState.Operation(SiteUseState.Kind.FORESTRY, id), area,
                    new SiteUseState.Grant(id, SiteUseState.Kind.FORESTRY, HOME, n + 1), Optional.empty()));
        }
        return new ForestryOwnerState(new CanonicalOwnerId(BOOT.worldId(), CanonicalOwnerId.Kind.FORESTRY, HOME), 0, sources, Optional.empty(), 0, 0, Map.of());
    }
    private static ExactItemStack axe(int number, int wear) {
        var tool = RULES.tools().require("minecraft:iron_axe");
        return new ExactItemStack(new SubjectId("item:forecast-axe-" + number), HOME, tool.itemKind(), 1,
                new InventoryCustody.ContainerSlot(new SubjectId("container:tools"), number),
                new ItemCondition(tool.durability(), tool.durability() - tool.maintenanceReserve() - wear));
    }
    private static OwnedForestrySupplyCapacity.Capacity capacity(ForestryOwnerState forest, ExactItemStack... axes) {
        var second = new ResidentProfile(new SubjectId("resident:forest-second"), PERSON.householdId(), HOME, PERSON.role(), PERSON.name(), PERSON.birthTick(),
                PERSON.skills(), PERSON.capabilities(), PERSON.characteristics(), PERSON.combatStyle(), PERSON.combatProfile());
        var receivers = new HashMap<String, List<BlockPosition>>();
        RULES.forestry().harvests().forEach(profile -> receivers.put(profile.outputItem(), List.of(ORIGIN)));
        return OwnedForestrySupplyCapacity.read(RULES, forest, ORIGIN, List.of(PERSON, second), List.of(axes), receivers, WINDOW, 0, Map.of());
    }
    @Test void anUnoccupiedCandidateGetsTheAxeBeforeAWorkerWithAnotherSourceJob() {
        var second = new ResidentProfile(new SubjectId("resident:forest-second"), PERSON.householdId(), HOME, PERSON.role(), PERSON.name(), PERSON.birthTick(),
                PERSON.skills(), PERSON.capabilities(), PERSON.characteristics(), PERSON.combatStyle(), PERSON.combatProfile());
        var forest = forest(new Tree(20, 0, 4, "minecraft:oak"));
        var receivers = Map.of("minecraft:oak_log", List.of(ORIGIN));
        var profiles = List.of(PERSON, second).stream().sorted(Comparator.comparing(ResidentProfile::id)).toList();
        var first = profiles.getFirst();
        var free = profiles.getLast();
        var baseline = OwnedForestrySupplyCapacity.planningCapacity(RULES, forest, ORIGIN, profiles, List.of(axe(1, 30)), receivers, WINDOW, 0, Map.of(), Map.of());
        var current = OwnedForestrySupplyCapacity.planningCapacity(RULES, forest, ORIGIN, profiles, List.of(axe(1, 30)), receivers, WINDOW, 0, Map.of(), Map.of(), Set.of(first.id()), HusbandryGround.none());
        assertEquals(first.id(), ((TimberProductionWitness) baseline.witnesses().values().iterator().next()).worker());
        assertEquals(free.id(), ((TimberProductionWitness) current.witnesses().values().iterator().next()).worker());
    }

    @Test void aTreeInTheWayOfTheFieldsIsQuotedBeforeACheaperOne() {
        var wooded = FieldClearingTest.overgrown(NaturalFirstFieldTest.world(new io.farfrontier.palemirror.frontier.v3.worldgen.SurfaceClimate("test:plain", 700, 700, true, false), false,
                FrontierRulesets.installed("frontier-v3-natural-solo-30-r19")).bootstrap());
        var ground = HusbandryGround.of(wooded); var farm = wooded.settlements().getFirst().structures().stream().filter(b -> b.kind() == StructureKind.FARM).findFirst().orElseThrow().anchor();
        BlockPosition field = null;
        for (int x = farm.x() - 72; x <= farm.x() + 72 && field == null; x++) for (int z = farm.z() - 72; z <= farm.z() + 72 && field == null; z++) if (ground.field(x, z)) field = new BlockPosition(x, 64, z);
        var forest = forest(new Tree(field.x(), field.z(), 4, "minecraft:birch"), new Tree(field.x() + 400, field.z(), 12, "minecraft:oak"));
        var receivers = Map.of("minecraft:oak_log", List.of(field.offset(400, 0, 0)), "minecraft:birch_log", List.of(field.offset(400, 0, 0)));
        var usual = OwnedForestrySupplyCapacity.planningCapacity(RULES, forest, field.offset(400, 0, 0), List.of(PERSON), List.of(axe(1, 200)), receivers, WINDOW, 0, Map.of(), Map.of(), Set.of(), HusbandryGround.none());
        var clearing = OwnedForestrySupplyCapacity.planningCapacity(RULES, forest, field.offset(400, 0, 0), List.of(PERSON), List.of(axe(1, 200)), receivers, WINDOW, 0, Map.of(), Map.of(), Set.of(), ground);
        assertTrue(first(usual, "minecraft:oak_log") < first(usual, "minecraft:birch_log"));
        assertTrue(first(clearing, "minecraft:birch_log") < first(clearing, "minecraft:oak_log"));
    }
    private static long first(OwnedForestrySupplyCapacity.Capacity capacity, String item) {
        return capacity.processes().stream().filter(process -> process.product().equals(item)).mapToLong(process -> process.releases().getFirst().afterTicks()).min().orElse(Long.MAX_VALUE);
    }
    private static long available(OwnedForestrySupplyCapacity.Capacity capacity, long tick) {
        return capacity.processes().stream().mapToLong(process -> process.recipesAvailableBy(tick)).sum();
    }
    @Test void declaredFuelReserveComesAfterBreadAndBeforeOtherStocks() {
        for (var id : List.of("frontier-v3-natural-solo-30-r7", "frontier-v3-natural-solo-30-r6")) {
            var rules = FrontierRulesets.installed(id); boolean reserve = id.endsWith("r7");
            var stockOwner = new CanonicalOwnerId(BOOT.worldId(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME);
            var stock = OwnedStockFixtures.fresh(stockOwner, new FungibleResourceLedger(Map.of(), Map.of(), Map.of(), Map.of()),
                    Map.of(new CanonicalOwnerId(BOOT.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, HOME), Set.of(io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.PRODUCTION)));
            var activity = SettlementActivityState.fresh(new CanonicalOwnerId(BOOT.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, HOME), List.of(PERSON.id()), rules.residentLife());
            var priorities = OwnedProductionDemand.calculate(new OwnedProductionDemand.Input(rules, HOME, stock, List.of(), List.of(), List.of(), activity, List.of(), List.of(PERSON),
                    Map.of("minecraft:charcoal", 30L, "minecraft:arrow", 128L, "minecraft:bread", 10L), List.of(), 0, WINDOW, Map.of())).coverage().orElseThrow().priorities();
            assertEquals(0, priorities.get("minecraft:bread"));
            assertEquals(2, priorities.get("minecraft:charcoal"));
            assertEquals(reserve ? 3 : 2, priorities.get("minecraft:arrow"), id);
        }
    }

    @Test void selectedTimberPrefixSurvivesProjectionRecoveryAndForeignLoss() {
        var forest = forest(new Tree(1, 0, 5, "minecraft:oak")); var capacity = capacity(forest, axe(0, 64));
        var stockOwner = new CanonicalOwnerId(BOOT.worldId(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME);
        var stock = OwnedStockFixtures.fresh(stockOwner, new FungibleResourceLedger(Map.of(), Map.of(), Map.of(), Map.of()),
                Map.of(new CanonicalOwnerId(BOOT.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, HOME), Set.of(io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.PRODUCTION)));
        var activity = SettlementActivityState.fresh(new CanonicalOwnerId(BOOT.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, HOME), List.of(PERSON.id()), RULES.residentLife());
        var input = new OwnedProductionDemand.Input(RULES, HOME, stock, List.of(), List.of(), List.of(), activity, List.of(), List.of(PERSON),
                Map.of("minecraft:oak_log", 3L), capacity.processes(), 0, WINDOW, capacity.wearExpenses()).withSourceWitnesses(capacity.witnesses());
        var chosen = OwnedProductionDemand.calculate(input);
        var requests = chosen.definition().orElseThrow().sourceRequests();
        assertEquals(1, requests.size()); var request = requests.getFirst();
        assertEquals(3, request.quantity(), "the full capacity ceiling is not a new physical order");
        var witness = (TimberProductionWitness) request.witness(); var tree = forest.sources().values().iterator().next().tree();
        assertEquals(axe(0, 64).id(), witness.tool()); assertEquals(List.of(tree.reference()), witness.visits().stream().map(TimberProductionWitness.Visit::source).toList());
        var economicOwner = new CanonicalOwnerId(BOOT.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME);
        var plan = new SettlementProductionPlan(economicOwner, 1, Set.of(), Set.of("minecraft:oak_log"), List.of(), Map.of("minecraft:oak_log", 3L),
                chosen.chain(), chosen.supply(), chosen.targets(), List.of(), List.of(), List.of(), requests);
        var economy = new SettlementEconomyState(economicOwner, 0, ResidentWorkPermissions.none(), 0, 0, Optional.empty(), Optional.empty());
        var published = new SettlementEconomyEvent.ProductionPlanned(0, plan).apply(economy);
        var recovered = io.farfrontier.palemirror.frontier.v3.persistence.SettlementEconomyCodec.snapshot(
                io.farfrontier.palemirror.frontier.v3.persistence.SettlementEconomyCodec.snapshot(published));
        assertEquals(requests, recovered.production().orElseThrow().sourceRequests());
        var accepted = stock.apply(new ResourceAllocationChanged(stockOwner,
                new OwnerOperationId(economicOwner, OwnerOperationId.Kind.RESOURCE_ALLOCATE, plan.sequence()), plan));
        var selection = TimberProductionRequests.select(accepted, forest);
        assertEquals(Set.of(witness.tool()), selection.quotedTools());
        assertEquals(Set.of(tree.reference()), selection.quotedTrees());
        assertEquals(5, selection.maximumLogs(PERSON, axe(0, 64), RULES, tree), "a wanted tree is cut whole, although the plan asked for three of its logs");
        assertEquals(0, selection.maximumLogs(PERSON, axe(1, 64), RULES, tree));
        assertTrue(TimberProductionRequests.select(stock, forest).quotedTrees().isEmpty());
        var cut = tree.extract(0, "owned:already-adopted"); var source = forest.sources().values().iterator().next();
        var changed = new ForestryOwnerState(forest.owner(), 1, Map.of(tree.declaration().id(), new ForestryOwnerState.Source(cut,
                source.operation(), source.area(), source.grant(), Optional.empty())), Optional.empty(), 0, 0, Map.of());
        var limits = TimberProductionRequests.constrain(requests, stock, changed, ProductionExecutionProgramme.limits(chosen));
        assertEquals(2L, limits.get(witness.process()));
        var enough = cut.extract(1, "owned:second").extract(2, "owned:third");
        var satisfied = new ForestryOwnerState(forest.owner(), 1, Map.of(tree.declaration().id(), new ForestryOwnerState.Source(enough,
                source.operation(), source.area(), source.grant(), Optional.empty())), Optional.empty(), 0, 0, Map.of());
        assertEquals(0, TimberProductionRequests.select(accepted, satisfied).maximumLogs(PERSON, axe(0, 64), RULES, enough), "a met request sends nobody back");
        var projected = OwnedProductionDemand.projectExecution(input, chosen, Map.of(), OwnedProductionDemand.TimedSupply.EMPTY, limits).demand();
        assertEquals(requests, projected.definition().orElseThrow().sourceRequests(), "a supply refresh cannot reset the captured prefix after one cut");
        assertTrue(projected.chain().stream().filter(process -> process.process().equals(witness.process())).mapToLong(process -> process.batches()).sum() <= 2);
        var lost = cut.without(1).without(2).without(3);
        var damaged = new ForestryOwnerState(forest.owner(), 2, Map.of(tree.declaration().id(), new ForestryOwnerState.Source(lost,
                source.operation(), source.area(), source.grant(), Optional.empty())), Optional.empty(), 0, 0, Map.of());
        assertEquals(new TimberProductionRequests.Progress(2, 1), TimberProductionRequests.progress(request, stock, damaged),
                "foreign losses remove capacity without completing our production request");
        assertTrue(TimberProductionRequests.needsRenewal(requests, stock, damaged, Map.of(witness.item(), 2L)));
    }

    @Test void equivalentWorkerCanExecuteTheChosenSourceButAnotherToolOrUnskilledWorkerCannot() {
        var forest = forest(new Tree(1, 0, 5, "minecraft:oak")); var tool = axe(0, 64);
        var witness = (TimberProductionWitness) capacity(forest, tool).witnesses().values().iterator().next();
        var substitute = new ResidentProfile(new SubjectId("resident:equivalent"), PERSON.householdId(), HOME, PERSON.role(), PERSON.name(), PERSON.birthTick(),
                PERSON.skills(), PERSON.capabilities(), PERSON.characteristics(), PERSON.combatStyle(), PERSON.combatProfile());
        assertNotEquals(witness.worker(), substitute.id());
        assertTrue(TimberProductionRequests.canExecute(witness, substitute, tool, RULES),
                "a forecast participant is not a permanent exclusive reservation of that resident");
        assertFalse(TimberProductionRequests.canExecute(witness, substitute, axe(1, 64), RULES), "tool substitution needs another resource decision");
        var capabilities = new EnumMap<HumanCapability, Integer>(HumanCapability.class); capabilities.putAll(PERSON.capabilities());
        capabilities.put(HumanCapability.EXTRACTION, 0);
        var unskilled = new ResidentProfile(substitute.id(), substitute.householdId(), HOME, substitute.role(), substitute.name(), substitute.birthTick(),
                substitute.skills(), capabilities, substitute.characteristics(), substitute.combatStyle(), substitute.combatProfile());
        assertFalse(TimberProductionRequests.canExecute(witness, unskilled, tool, RULES));
        var slowed = substitute.withCharacteristics(substitute.characteristics().withWorkModifiers(ResidentWorkModifiers.initial().with(
                new ResidentWorkModifiers.Modifier(new SubjectId("modifier:hungry-logger"), HumanCapability.EXTRACTION, 500))));
        var operation = RULES.workCatalog().require(witness.workKind(), WorkOperation.EXTRACT);
        int actualRate = io.farfrontier.palemirror.frontier.v3.model.tooling.ToolWorkRate.speedPermille(
                ResidentWorkStatistics.speedPermille(slowed, operation, RULES.workCatalog()), RULES.tools(), tool, RULES.forestry().tool());
        assertTrue(actualRate < witness.workSpeedPermille());
        assertTrue(TimberProductionRequests.canExecute(witness, slowed, tool, RULES), "a stale time estimate must not strand backed wood");
        var paidAtActualRate = WorkProgress.pending(operation.workUnits(), 0).resume(0, actualRate, Long.MAX_VALUE);
        assertTrue(paidAtActualRate.activeUntilTick() > Math.ceilDiv(operation.workUnits() * 1000L, witness.workSpeedPermille()),
                "slower permission does not grant the forecast's faster work clock");
        var request = SourceProductionRequest.selected(witness, 3);
        var admission = new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(BOOT.worldId(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, slowed.id()),
                new OwnerOperationId(forest.owner(), OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.FORESTRY, new SubjectId("forest-work:slow"), ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var endpoint = new ShipmentEndpoint.Depot(HOME, new SubjectId("building:forest"), new SubjectId("container:tools"), new SurfaceAnchor(ORIGIN));
        var toolOwner = new CanonicalOwnerId(BOOT.worldId(), CanonicalOwnerId.Kind.EXACT_CUSTODY, tool.id());
        var claim = new ExactEquipmentChange.Reserve(toolOwner, new OwnerOperationId(forest.owner(), OwnerOperationId.Kind.EQUIPMENT_RESERVE, 1), 0, tool, admission, endpoint);
        var tree = forest.sources().values().iterator().next().tree();
        var work = new ForestryJob.Work(TreeFelling.prepareKnown(tree, admission.successor(), new SurfaceAnchor(ORIGIN), "forestry:slow", RULES.forestry()),
                0, WorkProgress.pending(operation.workUnits(), 0), Optional.empty(), Optional.empty());
        var job = new ForestryJob(admission, ForestryJob.Phase.TO_TREE, claim, endpoint, new InventoryCustody.ContainerSlot(endpoint.containerId(), 0),
                Optional.empty(), Optional.of(work), Optional.empty(), Optional.empty(), new SurfaceAnchor(ORIGIN), Optional.empty(), 1, 0).withSourceUse(request.use());
        var retained = new ForestryOwnerState(forest.owner(), 1, forest.sources(), forest.pending(), 0, 1, Map.of(slowed.id(), job));
        var equipment = List.of(ExactEquipmentState.fresh(toolOwner, tool, Map.of(forest.owner(), Set.of(ActorActivityKind.FORESTRY))));
        var observation = TimberProductionRequests.performance(request, retained, RULES, equipment, List.of(slowed)).getFirst();
        assertTrue(observation.slower()); assertEquals(actualRate, observation.actualRatePermille());
        var next = new TimberProductionWitness(witness.producer(), witness.process(), witness.item(), 10, witness.worker(), witness.tool(), witness.workKind(),
                witness.workSpeedPermille(), witness.visits().stream().map(visit -> new TimberProductionWitness.Visit(visit.source(), visit.producedBefore(),
                    visit.quantity(), visit.workTicks(), Math.max(10, visit.releasedAtTick()), Optional.of(request.use()))).toList());
        var renewed = SourceProductionRequest.selected(next, 3);
        assertNotEquals(request.id(), renewed.id());
        assertTrue(TimberProductionRequests.performance(renewed, retained, RULES, equipment, List.of(slowed)).getFirst().slower(),
                "the selected exact visit explicitly continues this job's older source use");
        assertTrue(TimberProductionRequests.performance(request, retained, RULES, equipment, List.of()).isEmpty());
        var returning = new ForestryOwnerState.JobChanged(slowed.id(), Optional.of(job), Optional.of(job.phase(ForestryJob.Phase.TO_RETURN_TOOL, 10))).apply(retained);
        assertTrue(TimberProductionRequests.performance(request, returning, RULES, equipment, List.of(slowed)).isEmpty(),
                "tool return is not unfinished productive labour");
    }

    @Test void anAlreadyCreditedChildDoesNotConsumeTheNewRetainedPrefixAfterSourceAcknowledgement() {
        var forest = forest(new Tree(1, 0, 5, "minecraft:oak")); var axe = axe(0, 64);
        var tree = forest.sources().values().iterator().next().tree();
        var prior = new ForestrySupplyContinuation(ORIGIN, Optional.of(new ForestrySupplyContinuation.Cut(tree.declaration().id(), 4, 20,
                new SurfaceAnchor(ORIGIN), 20, 1)), Optional.of(ORIGIN), 20, 0, false);
        var receivers = Map.of("minecraft:oak_log", List.of(ORIGIN));
        var capacity = OwnedForestrySupplyCapacity.read(RULES, forest, ORIGIN, List.of(PERSON), List.of(axe), receivers, WINDOW, 0, Map.of(), Map.of(PERSON.id(), prior));
        var witness = (TimberProductionWitness) capacity.witnesses().values().iterator().next();
        var request = SourceProductionRequest.selected(witness, 4);
        assertEquals(4, TimberProductionRequests.remaining(request, tree));
        assertEquals(4, TimberProductionRequests.remaining(request, tree.extract(0, "old:credited-child")),
                "late source acknowledgement cannot subtract an effect already excluded from the forecast");
        assertEquals(3, TimberProductionRequests.remaining(request, tree.extract(0, "old:credited-child").extract(1, "new:selected-child")));
    }

    @Test void optionalDistantStumpCannotDelayTheSameNearbyWood() {
        var near = new Tree(1, 0, 5, "minecraft:oak"); var other = new Tree(-1, 0, 5, "minecraft:oak");
        var before = capacity(forest(near, other), axe(0, 64));
        var after = capacity(forest(near, other, new Tree(1500, 0, 1, "minecraft:oak")), axe(0, 64));
        long ready = before.processes().getFirst().completionTicks(10);
        assertEquals(10, available(before, ready));
        assertTrue(available(after, ready) >= 10, "new alternatives cannot remove an unchanged feasible prefix");
        assertEquals(before.processes().getFirst().labourTicks(10), after.processes().getFirst().labourTicks(10));
    }
    /** The only woodcutter of a settlement spent half a day on one acacia log while whole oaks stood. */
    @Test void oneLogTreesAreNoOfferWhileARealTreeStandsAndAnAxeCanFellIt() {
        var scrap = new Tree(300, 0, 1, "minecraft:acacia"); var oak = new Tree(60, 0, 16, "minecraft:oak");
        var both = capacity(forest(scrap, oak), axe(0, 200), axe(1, 200));
        assertEquals(Set.of("minecraft:oak_log"), both.processes().stream().map(SupplyPlanner.Process::product).collect(java.util.stream.Collectors.toSet()));
        assertEquals(16, available(both, WINDOW.ticks()));
        assertEquals(1, available(capacity(forest(scrap), axe(0, 200)), WINDOW.ticks()), "without a better tree even one log is an offer");
        assertEquals(1, available(capacity(forest(scrap, oak), axe(0, 10)), WINDOW.ticks()), "a tree no present axe can fell does not hide it");
        assertEquals(21, available(capacity(forest(new Tree(80, 0, 5, "minecraft:acacia"), oak), axe(0, 200)), WINDOW.ticks()), "a small tree nearby stays worth the walk");
    }
    @Test void twoWorkersCannotCompleteThreeVisitsAtTheirFirstRelease() {
        var result = capacity(forest(new Tree(1, 0, 5, "minecraft:oak"), new Tree(-1, 0, 5, "minecraft:oak"),
                new Tree(0, 1, 5, "minecraft:oak")), axe(0, 64), axe(1, 64));
        long first = result.processes().stream().mapToLong(SupplyPlanner.Process::firstOutputDelayTicks).max().orElseThrow();
        assertEquals(10, available(result, first));
        assertEquals(15, available(result, WINDOW.ticks()));
    }
    @Test void aWornAxeInStorageCannotHideAnAvailableWorkingAxe() {
        var woods = forest(new Tree(1, 0, 5, "minecraft:oak"), new Tree(-1, 0, 5, "minecraft:oak"),
                new Tree(0, 1, 5, "minecraft:oak"));
        var weak = axe(0, 5);
        var good = axe(2, 64);
        assertEquals(15, available(capacity(woods, weak, axe(1, 5), good), WINDOW.ticks()));
    }
    @Test void theSameAxeCannotFundWholeTreesOfTwoSpeciesTwice() {
        var woods = forest(new Tree(1, 0, 5, "minecraft:oak"), new Tree(-1, 0, 5, "minecraft:birch"));
        assertEquals(10, available(capacity(woods, axe(0, 64)), WINDOW.ticks()), "both species must be eligible in this fixture");
        var result = capacity(woods, axe(0, 7));
        assertEquals(5, available(result, WINDOW.ticks()));
        assertTrue(result.processes().stream().allMatch(p -> p.finite().orElseThrow().available().equals(Map.of("item:forecast-axe-0", 7L))));
    }
    @Test void anotherVisitMustPayItsActualCumulativeLabour() {
        var process = new SupplyPlanner.Process("source:visits", "minecraft:oak_log", 1, Map.of(), 0, Map.of(), 0,
                100, 100, 10, 100, Map.of("worker", 150L), 1,
                List.of(new SupplyPlanner.OutputRelease(100, 5), new SupplyPlanner.OutputRelease(500, 10)), Optional.empty(),
                List.of(new FiniteProductionCapacity.Limit(5, 100), new FiniteProductionCapacity.Limit(10, 500)));
        var allocation = new ProductionChainAllocation(List.of(process), Map.of("minecraft:oak_log", 0L), Map.of(), Map.of("worker", 150L), Map.of(), Map.of("minecraft:oak_log", 1L));
        var first = allocation.allocate("minecraft:oak_log", 10, 1000, Set.of(process.id()));
        assertEquals(5, first.quantity());
        assertEquals(0, first.next().allocate("minecraft:oak_log", 1, 1000, Set.of(process.id())).quantity(), "a second caller cannot reuse the first visit's paid work");
    }
}
