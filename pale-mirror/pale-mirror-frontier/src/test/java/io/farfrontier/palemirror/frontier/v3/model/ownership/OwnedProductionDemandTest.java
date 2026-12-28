package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityCapability;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.model.economy.HouseholdServiceValuation;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.tooling.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.FiniteProductionCapacity;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionRequirement;
import io.farfrontier.palemirror.frontier.v3.model.supply.SourcingMarket;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner;
import io.farfrontier.palemirror.frontier.v3.model.supply.LocalHaul;
import io.farfrontier.palemirror.frontier.v3.model.supply.SupplyReservePlanner;
import io.farfrontier.palemirror.frontier.v3.model.economy.EconomicExchangePlanning;
import io.farfrontier.palemirror.frontier.v3.model.economy.EconomicExportPlanning;
import io.farfrontier.palemirror.frontier.v3.model.economy.HouseholdServiceValuation;
import io.farfrontier.palemirror.frontier.v3.model.market.DeliveryCost;
import java.util.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPortfolioChoice;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPlanningEvidence;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPlanningIncomplete;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionMaterialWitness;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

class OwnedProductionDemandTest {
    @Test void anOlderFungibleOutputStillBlocksAnAdmittedIndividualSuccessor() {
        var held = batchStock(Map.of("minecraft:oak_planks", 1));
        var forge = station("switching_forge", ProductionEquipment.FORGE, ProductionStationSpec.Capability.FABRICATION);
        var recipe = RULES.production().recipes().stream().filter(value -> value.product().itemKind().equals("minecraft:stone_hoe")).findFirst().orElseThrow();
        var source = held.stock().resources().accounts().values().stream().filter(account -> !account.lotQuantities().isEmpty()).findFirst().orElseThrow();
        var output = forge.station().custody(ActorContainerItemOrder.StationPort.OUTPUT);
        var ledger = held.stock().resources().transferToNewAccount(source.id(), new CustodyAccount(ContainerResourceAccounts.id(output), output, source.lotQuantities(), Map.of()));
        var stock = OwnedStockFixtures.fresh(STOCK, ledger, held.stock().controllers());
        forge = forge.prepared(new StationSupplyOrder(forge.owner(), forge.revision() + 1, recipe.id(), 1,
                Map.of("minecraft:cobblestone", 2, "minecraft:stick", 2), Optional.empty(), new SubjectId("lot:next-hoe"))).apply(forge);
        assertTrue(StationDeliveryNeeds.read(RULES, forge, stock, held.stores(), List.of(), FLOOR, 1000, 0).stream()
                .filter(need -> need.route() instanceof CargoDeliveryNeed.Collect).anyMatch(CargoDeliveryNeed::unblocksWork),
                "an individual result needs the whole output slot even when the older material occupies only one unit");
    }
    @ParameterizedTest @CsvSource({"2000,true", "200,false"})
    void aSingleLogBacksOnlyTheBatchesThatTheActualWorkerCanFinish(int factor, boolean feasible) {
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        worker = worker.withCharacteristics(worker.characteristics().withWorkModifiers(ResidentWorkModifiers.initial().with(
                new ResidentWorkModifiers.Modifier(new SubjectId("modifier:speed"), HumanCapability.INDUSTRY, factor))));
        var living = List.of(worker);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var oven = station("single_log", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var held = batchStock(Map.of("minecraft:wheat", 3, "minecraft:oak_log", 1));
        var input = new OwnedProductionDemand.Input(RULES, HOME, held.stock(), held.stores(), List.of(), List.of(), household,
                List.of(oven), living, Map.of(FoodCatalog.BREAD, 1L), List.of(), 0, new SupplyPlanningWindow(24000));
        var recipe = RULES.production().require(BakeryRecipes.BREAD);
        long heat = ProductionFuelPolicy.batchBurnTicks(RULES.workCatalog(), recipe, StationSupplyPlanning.provisioningSpeed(RULES, recipe, living));
        assertEquals(feasible, heat <= RULES.production().requireFuel("minecraft:oak_log").burnTicks());
        var proposal = OwnedProductionDemand.calculateDomestic(input, SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
        assertEquals(feasible, proposal.chain().stream().anyMatch(process -> process.product().equals(FoodCatalog.BREAD)), () -> diagnostic(proposal));
        var projected = OwnedProductionDemand.projectExecution(input, proposal, Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
        var plan = SettlementProductionPlanning.choose(RULES, guardEconomy(0), held.stock(), held.stores(), List.of(), living,
                household, List.of(oven), List.of(), projected, 0);
        assertEquals(feasible, plan.step(oven.owner()).isPresent(), "forecast and actual station admission must agree on this same log");
    }

    /** Under r19 a log is worth more as charcoal. It bakes only for somebody who is hungry already, and not beside real fuel. */
    @ParameterizedTest @CsvSource({"0,0,false,false", "0,1,true,false", "60000,0,true,true", "60000,1,true,false"})
    void woodBakesBreadOnlyAsALastResort(long tick, int charcoal, boolean bakes, boolean onWood) {
        var rules = FrontierRulesets.installed("frontier-v3-natural-solo-30-r19");
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        worker = worker.withCharacteristics(worker.characteristics().withWorkModifiers(ResidentWorkModifiers.initial().with(
                new ResidentWorkModifiers.Modifier(new SubjectId("modifier:speed"), HumanCapability.INDUSTRY, 2000))));
        var living = List.of(worker);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), rules.residentLife());
        var oven = station("last_resort", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var goods = new TreeMap<>(Map.of("minecraft:wheat", 3, "minecraft:oak_log", 4));
        if (charcoal > 0) goods.put("minecraft:charcoal", charcoal);
        var held = batchStock(goods);
        assertEquals(tick > 0, HouseholdFoodDemand.someoneGoesHungry(rules, living, household, held.stock(), tick));
        var input = new OwnedProductionDemand.Input(rules, HOME, held.stock(), held.stores(), List.of(), List.of(), household,
                List.of(oven), living, Map.of(FoodCatalog.BREAD, 1L), List.of(), tick, new SupplyPlanningWindow(24000));
        var proposal = OwnedProductionDemand.calculateDomestic(input, SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
        var bread = proposal.chain().stream().filter(process -> process.product().equals(FoodCatalog.BREAD)).findFirst();
        assertEquals(bakes, bread.isPresent(), () -> diagnostic(proposal));
        bread.ifPresent(process -> assertEquals(Set.of(onWood ? "minecraft:oak_log" : "minecraft:charcoal"), process.fuels().keySet()));
        var projected = OwnedProductionDemand.projectExecution(input, proposal, Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
        var plan = SettlementProductionPlanning.choose(rules, guardEconomy(0), held.stock(), held.stores(), List.of(), living,
                household, List.of(oven), List.of(), projected, tick);
        assertEquals(bakes, plan.step(oven.owner()).isPresent(), "the station follows the fuel the plan chose");
    }

    @Test void currentSourcePreparationKeepsTheChosenBreadChainButCannotFundAnOven() {
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var house = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var oven = station("source_continuation", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var held = batchStock(Map.of("minecraft:wheat", 12));
        var source = new SupplyPlanner.Process("forest:bread-continuation", "minecraft:oak_log", 1, Map.of(), 0, Map.of(), 0,
                8, 8, 12, 8, Map.of(worker.id().value(), 12000L));
        var tree = new io.farfrontier.palemirror.frontier.v3.model.forestry.TreeReference(
                new io.farfrontier.palemirror.frontier.v3.model.forestry.TreeId(new UUID(0, 32)), 1,
                new io.farfrontier.palemirror.frontier.v3.model.forestry.ForestRegion(0, 0));
        var quoted = new TimberProductionWitness(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.FORESTRY, HOME),
                source.id(), source.product(), 0, worker.id(), new SubjectId("item:quoted-axe"), source.product(), 1000,
                List.of(new TimberProductionWitness.Visit(tree, 0, 12, 96, 96)));
        var original = new OwnedProductionDemand.Input(RULES, HOME, held.stock(), held.stores(), List.of(), List.of(), house,
                List.of(oven), List.of(worker), Map.of(FoodCatalog.BREAD, 4L), List.of(source), 0, new SupplyPlanningWindow(24000))
                .withSourceWitnesses(Map.of(source.id(), quoted));
        var decision = OwnedProductionDemand.calculateDomestic(original, SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
        var selected = decision.definition().orElseThrow().sourceRequests().getFirst();
        var limits = ProductionExecutionProgramme.limits(decision);
        var plan = SettlementProductionPlanning.choose(RULES, guardEconomy(0), held.stock(), held.stores(), List.of(), List.of(worker),
                house, List.of(oven), List.of(), decision, 0);
        var stock = held.stock().apply(new ResourceAllocationChanged(STOCK,
                new OwnerOperationId(plan.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, plan.sequence()), plan));
        var calculation = new OwnerCalculationDependency("source-test-process", 1,
                new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner(
                        io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner.Kind.SETTLEMENT, HOME), Optional.empty());
        var wait = new OwnerWait(calculation, OwnerWait.ExpectedResult.CALCULATION_COMPLETION, "actual worker admission", 0);
        var pursuit = new SourceProductionPursuit(selected, Optional.empty(), Optional.empty(), Optional.of(wait));
        java.util.function.BiFunction<ResourceStockState, List<SourceProductionPursuit>, OwnedProductionDemand.Input> current = (resources, pursuits) ->
                new OwnedProductionDemand.Input(RULES, HOME, resources, held.stores(), List.of(), List.of(), house,
                        List.of(oven), List.of(worker), original.consumableTargets(), original.sources(), 1, original.window())
                        .withSourcePursuits(pursuits);
        var waiting = OwnedProductionDemand.projectExecution(current.apply(stock, List.of(pursuit)), decision, Map.of(), OwnedProductionDemand.TimedSupply.EMPTY, limits);
        assertFalse(waiting.materialContinuation().awaiting().isEmpty(), () -> waiting.materialContinuation().toString());
        assertTrue(waiting.unbackedProcesses().isEmpty(), () -> waiting.unbackedProcesses() + " " + waiting.materialContinuation());
        assertEquals(Set.of(calculation.resultKey()), waiting.materialContinuation().results());
        var publications = new OwnerVersionDependency(Map.of(selected.witness().producer(), 7L));
        var clockWait = new OwnerWait(new OwnerReviewDependency(publications, OptionalLong.of(100)),
                OwnerWait.ExpectedResult.PUBLICATION_OR_DEADLINE, "PRODUCER_REVIEW", 0);
        var clockPursuit = new SourceProductionPursuit(selected, Optional.empty(), Optional.empty(), Optional.of(clockWait), "WAITING_REVIEW");
        var timed = OwnedProductionDemand.projectExecution(current.apply(stock, List.of(clockPursuit)), decision, Map.of(), OwnedProductionDemand.TimedSupply.EMPTY, limits);
        assertTrue(timed.unbackedProcesses().isEmpty());
        assertEquals(Set.of(clockPursuit.resultKey()), timed.materialContinuation().results());
        assertTrue(timed.materialContinuation().current(99));
        assertFalse(timed.materialContinuation().current(100), "a timed producer wait must be revalidated at its actual service boundary");
        assertEquals(0, stock.resources().totalQuantity(HOME, "minecraft:oak_log"), "expected source output is never inventory");
        var physical = SettlementProductionPlanning.choose(RULES, guardEconomy(0), stock, held.stores(), List.of(), List.of(worker),
                house, List.of(oven), List.of(), waiting, 1);
        assertTrue(physical.steps().stream().flatMap(step -> step.preparation().stream()).noneMatch(physical::authorizesPreparation),
                "a conditional predecessor must not authorize spending missing fuel");
        var retired = OwnedProductionDemand.projectExecution(current.apply(stock, List.of()), decision, Map.of(), OwnedProductionDemand.TimedSupply.EMPTY, limits);
        assertFalse(retired.unbackedProcesses().isEmpty(), "retiring or failing preparation must expose the unsupported chain again");
        var ready = new SourceProductionPursuit(selected, Optional.empty(), Optional.empty(), Optional.of(wait), "RESULT_READY");
        assertTrue(OwnedProductionDemand.projectExecution(current.apply(stock, List.of(ready)), decision, Map.of(), OwnedProductionDemand.TimedSupply.EMPTY, limits)
                .unbackedProcesses().isEmpty(), "a ready calculation is still only a continuation, not harvested stock");
        var stale = new SourceProductionPursuit(new SourceProductionRequest.Use(new SubjectId("source:retired-selection"),
                selected.use().producer(), selected.use().process(), selected.use().capturedAtTick()), selected.quantity(),
                Optional.empty(), Optional.empty(), Optional.of(wait), "PREPARING");
        assertFalse(OwnedProductionDemand.projectExecution(current.apply(stock, List.of(stale)), decision, Map.of(), OwnedProductionDemand.TimedSupply.EMPTY, limits)
                .unbackedProcesses().isEmpty(), "another generation of the same source process is not this predecessor");
        // The source effect is now acknowledged, but the actual logs are
        // still on the worker's retained PLACE instruction, not in a depot.
        int logCount = Math.toIntExact(selected.quantity());
        var log = new ResourceLot(new SubjectId("lot:actually-carried-logs"), HOME, source.product(), logCount, "actual source output", List.of());
        var otherLog = new ResourceLot(new SubjectId("lot:other-carried-log"), HOME, source.product(), 1, "unrelated cargo", List.of());
        var lots = new HashMap<>(stock.resources().lots()); lots.put(log.id(), log); lots.put(otherLog.id(), otherLog);
        var actorCargo = new SubjectId("account:actual-source-cargo"); var actorCustody = new ResourceCustody.Actor(worker.id());
        var accounts = new HashMap<>(stock.resources().accounts()); accounts.put(actorCargo,
                new CustodyAccount(actorCargo, actorCustody, Map.of(log.id(), logCount, otherLog.id(), 1), Map.of()));
        var resources = new FungibleResourceLedger(lots, stock.resources().claims(), accounts, stock.resources().bindings());
        var oldProgress = stock.allocations().materialProgress();
        var produced = new ProductionMaterialProgress(oldProgress.programme(), oldProgress.orders(), Map.of("actual-log-output",
                new ProductionMaterialProgress.Receipt("actual-log-output", new OwnerOperationId(selected.use().producer(),
                        OwnerOperationId.Kind.RESOURCE_EXTRACTION_ACCRUED, 1), source.product(), logCount, Optional.of(selected.use()), Optional.empty(), Map.of())), true);
        var oldAllocation = stock.allocations();
        var allocation = new ResourceAllocationState(oldAllocation.plan(), oldAllocation.remaining(), oldAllocation.unassigned(), oldAllocation.shortfalls(),
                oldAllocation.consumptions(), oldAllocation.householdConsumed(), produced);
        var carried = new ResourceStockState(stock.owner(), stock.revision(), resources, stock.sources(), stock.controllers(), stock.access(),
                stock.accessSequences(), stock.operationSequences(), stock.pending(), stock.closed(), stock.unattempted(), stock.cold(),
                stock.stationUses(), stock.nativeEffects(), stock.extractions(), stock.cargo(), stock.mobile(), allocation);
        var actorExecution = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId(worker.id(), ActorActivityKind.FORESTRY,
                new SubjectId("job:actual-source-delivery"), 1);
        var warehouse = held.stores().getFirst(); var destination = new ResourceCustody.Container(warehouse.id());
        var portion = new ActorContainerItemOrder.Portion.Fungible(actorCargo, actorCustody, ContainerResourceAccounts.id(destination), destination,
                Optional.empty(), source.product(), Map.of(log.id(), logCount));
        var place = new ActorContainerItemOrder(actorExecution.activityOwnerId(), worker.id(), ActorContainerItemOrder.Direction.PLACE, portion,
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(warehouse.id()), FLOOR, new ActorItemSlot.Pocket(0), 1, 1);
        var transit = new ProductionMaterialTransit(actorExecution, place);
        var delivering = current.apply(carried, List.of()).withMaterialTransits(List.of(transit, transit));
        var inTransit = OwnedProductionDemand.projectExecution(delivering, decision, Map.of(), OwnedProductionDemand.TimedSupply.EMPTY, limits);
        assertTrue(inTransit.unbackedProcesses().isEmpty(), () -> "owned material disappeared during delivery: " + inTransit.materialContinuation());
        assertEquals(Set.of(transit.continuationKey()), inTransit.materialContinuation().results());
        assertEquals(logCount, transit.heldQuantity(resources, HOME), "unrelated cargo outside the retained manifest must not enlarge the delivery");
        assertEquals(0, OwnedStockAvailability.stored(carried, held.stores()).getOrDefault(source.product(), 0), "a carrier is not warehouse inventory");
        assertFalse(OwnedProductionDemand.projectExecution(current.apply(carried, List.of()), decision, Map.of(), OwnedProductionDemand.TimedSupply.EMPTY, limits)
                .unbackedProcesses().isEmpty(), "an orphaned cargo account is not a receiving continuation");
        var empty = batchStock();
        var lost = new ResourceStockState(stock.owner(), stock.revision(), empty.stock().resources(), stock.sources(), stock.controllers(),
                stock.access(), stock.accessSequences(), stock.operationSequences(), stock.pending(), stock.closed(), stock.unattempted(),
                stock.cold(), stock.stationUses(), stock.nativeEffects(), stock.extractions(), stock.cargo(), stock.mobile(), stock.allocations());
        assertFalse(OwnedProductionDemand.projectExecution(current.apply(lost, List.of(pursuit)), decision, Map.of(), OwnedProductionDemand.TimedSupply.EMPTY, limits)
                .unbackedProcesses().isEmpty(), "pursuing fuel cannot hide genuinely missing grain");
    }

    @Test void selectedTransferCapsStillLimitAContestedResidualPool() {
        assertEquals(1L, io.farfrontier.palemirror.frontier.v3.model.supply.SharedCapacityAllocation.boundedDeficit(
                Map.of("shared-source", 3L), Map.of("first", Map.of("shared-source", 1L), "second", Map.of("shared-source", 3L)),
                Map.of("first", 2L, "second", 1L)), "enough total production cannot enlarge its chosen edge to the first consumer");
        assertEquals(1L, io.farfrontier.palemirror.frontier.v3.model.supply.SharedCapacityAllocation.boundedDeficit(
                Map.of("shared-source", 3L), Map.of("first", Map.of("shared-source", 2L), "second", Map.of("shared-source", 2L)),
                Map.of("first", 2L, "second", 2L)), "separate eligible consumers cannot spend the same output twice");
    }

    @Test void aPartialBatchUsesRemainingSelectedTransfersAndDoesNotReuseItsOldHeat() {
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var house = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var oven = station("partial_source", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var held = batchStock(Map.of("minecraft:wheat", 6));
        var tree = new io.farfrontier.palemirror.frontier.v3.model.forestry.TreeReference(
                new io.farfrontier.palemirror.frontier.v3.model.forestry.TreeId(new UUID(0, 33)), 1,
                new io.farfrontier.palemirror.frontier.v3.model.forestry.ForestRegion(0, 0));
        var quoted = new TimberProductionWitness(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.FORESTRY, HOME),
                "forest:partial", "minecraft:oak_log", 0, worker.id(), new SubjectId("item:partial-axe"), "minecraft:oak_log", 1000,
                List.of(new TimberProductionWitness.Visit(tree, 0, 1, 10, 10)));
        var request = SourceProductionRequest.selected(quoted, 1);
        var bake = RULES.production().require(BakeryRecipes.BREAD); String scope = oven.owner().subject().value();
        var source = new ProductionMaterialWitness.Event(
                "logs", quoted.process(), Optional.empty(), Optional.empty(), quoted.item(), 1, 1, 0, 0, 1);
        var batch = new ProductionMaterialWitness.Event(
                "batch", "captured:oven", Optional.of(scope), Optional.of(scope), FoodCatalog.BREAD, 2, 2, 1, 1, 2);
        var next = new ProductionMaterialWitness.Event(
                "next", "captured:oven", Optional.of(scope), Optional.of(scope), FoodCatalog.BREAD, 1, 1, 2, 3, 4);
        var calculation = new OwnerCalculationDependency("partial-process", 1,
                new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner(
                        io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner.Kind.SETTLEMENT, HOME), Optional.empty());
        var pursuit = new SourceProductionPursuit(request, Optional.empty(), Optional.empty(), Optional.of(new OwnerWait(calculation,
                OwnerWait.ExpectedResult.CALCULATION_COMPLETION, "actual preparation", 10)));
        for (boolean successor : List.of(false, true)) {
            var witness = new ProductionMaterialWitness("partial-invocation",
                    successor ? List.of(source, batch, next) : List.of(source, batch),
                    List.of(new ProductionMaterialWitness.Supply(
                                    ProductionMaterialWitness.Origin.STOCK, "minecraft:wheat", 9, 0, Optional.empty(), Optional.empty()),
                            new ProductionMaterialWitness.Supply(
                                    ProductionMaterialWitness.Origin.STOCK, quoted.item(), 1, 0, Optional.empty(), Optional.empty()),
                            new ProductionMaterialWitness.Supply(
                                    ProductionMaterialWitness.Origin.PRODUCTION, quoted.item(), 1, 1, Optional.of(source.id()), Optional.empty())),
                    successor ? List.of(new ProductionMaterialWitness.Requirement(
                                    ProductionMaterialWitness.Use.INPUT, "minecraft:wheat", 6, 1, Optional.of(batch.id()), Optional.of(scope)),
                            new ProductionMaterialWitness.Requirement(
                                    ProductionMaterialWitness.Use.FUEL, quoted.item(), 2, 1, Optional.of(batch.id()), Optional.of(scope)),
                            new ProductionMaterialWitness.Requirement(
                                    ProductionMaterialWitness.Use.INPUT, "minecraft:wheat", 3, 3, Optional.of(next.id()), Optional.of(scope)))
                            : List.of(new ProductionMaterialWitness.Requirement(
                                    ProductionMaterialWitness.Use.INPUT, "minecraft:wheat", 6, 1, Optional.of(batch.id()), Optional.of(scope)),
                            new ProductionMaterialWitness.Requirement(
                                    ProductionMaterialWitness.Use.FUEL, quoted.item(), 2, 1, Optional.of(batch.id()), Optional.of(scope))),
                    successor ? List.of(new ProductionMaterialWitness.Transfer(0, 0, 6),
                            new ProductionMaterialWitness.Transfer(1, 1, 1),
                            new ProductionMaterialWitness.Transfer(2, 1, 1),
                            new ProductionMaterialWitness.Transfer(0, 2, 3))
                            : List.of(new ProductionMaterialWitness.Transfer(0, 0, 6),
                            new ProductionMaterialWitness.Transfer(1, 1, 1),
                            new ProductionMaterialWitness.Transfer(2, 1, 1)),
                    successor ? List.of(new ProductionMaterialWitness.HeatTransfer(
                            Optional.of(batch.id()), next.id(), scope, 200, 100, 2, 3)) : List.of());
            var producers = new HashMap<String, ProductionMaterialProgramme.Producer>();
            producers.put(source.id(), ProductionMaterialProgramme.Source.of(request));
            producers.put(batch.id(), new ProductionMaterialProgramme.Station(oven.owner().subject(), bake.id().value(), Optional.empty(), Optional.empty()));
            if (successor) producers.put(next.id(), producers.get(batch.id()));
            var programme = new ProductionMaterialProgramme(STOCK, 0, Optional.empty(), witness, producers);
            var output = new SubjectId("output:first-real-bread");
            var progress = new ProductionMaterialProgress(Optional.of(programme), Map.of(output,
                    new ProductionMaterialProgress.Order(oven.owner(), bake.id().value(), output, 1)),
                    Map.of("actual-first-bread", new ProductionMaterialProgress.Receipt("actual-first-bread",
                            new OwnerOperationId(oven.owner(), OwnerOperationId.Kind.RESOURCE_STATION_USE, 1), FoodCatalog.BREAD, 1,
                            Optional.empty(), Optional.of(output), Map.of("minecraft:wheat", 3L))), true);
            var plan = new SettlementProductionPlan(guardEconomy(0).owner(), 1, Set.of(), Set.of(), List.of(), Map.of(), List.of(),
                    new SupplyPlanner.Plan(Map.of()), Map.of(), List.of(), List.of(), List.of(), List.of(request), Optional.of(programme));
            var allocation = new ResourceAllocationState(Optional.of(plan), Map.of(), Map.of(), Set.of(), Map.of(), Map.of(), progress);
            var before = held.stock();
            var stock = new ResourceStockState(STOCK, before.revision(), before.resources(), before.sources(), before.controllers(), before.access(),
                    before.accessSequences(), before.operationSequences(), before.pending(), before.closed(), before.unattempted(), before.cold(),
                    before.stationUses(), before.nativeEffects(), before.extractions(), before.cargo(), before.mobile(), allocation);
            var remainder = ProductionRemainder.capture(plan, stock, Map.of(request.use(), request.quantity())).orElseThrow();
            assertEquals(successor ? 2L : 1L, remainder.stations().values().stream().mapToLong(Long::longValue).sum(),
                    "confirmed output is subtracted before importing the unfinished producer, not counted again as required production");
            assertTrue(ProductionRemainder.capture(plan, stock, Map.of()).isEmpty(), "missing source publication is not a zero remainder");
            var orders = remainder.workshopOrders();
            assertTrue(orders.sources().isEmpty(), "gathering may choose other cells and trees");
            assertEquals(remainder.stations(), orders.stations(), "the ordered goods stay ordered");
            assertThrows(IllegalArgumentException.class, () -> new ProductionRemainder(remainder.owner(), remainder.programme(), remainder.capturedAt(),
                    remainder.sources(), remainder.stations(), true));
            var settled = new ProductionRemainder(remainder.owner(), remainder.programme(), remainder.capturedAt(), Map.of(), Map.of());
            assertTrue(remainder.covers(settled)); assertFalse(settled.covers(remainder));
            assertFalse(remainder.covers(new ProductionRemainder(remainder.owner(), "different-programme", remainder.capturedAt(), Map.of(), Map.of())));
            var input = new OwnedProductionDemand.Input(RULES, HOME, stock, held.stores(), List.of(), List.of(), house,
                    List.of(oven), List.of(worker), Map.of(), List.of(), 10, new SupplyPlanningWindow(24000)).withSourcePursuits(List.of(pursuit));
            var result = ProductionMaterialContinuation.assess(input, programme, List.of(request),
                    Map.of(quoted.process(), 1L, bake.id().value(), successor ? 2L : 1L), Map.of());
            assertFalse(result.unknown().containsKey(batch.id()), "spent stock fuel must not hide the remaining selected source transfer");
            var batchCoverage = result.coverage().stream().filter(event -> event.event().equals(batch.id())).findFirst().orElseThrow();
            assertEquals(1L, batchCoverage.completedBatches()); assertEquals(1L, batchCoverage.remainingBatches());
            assertEquals(1L, batchCoverage.confirmedWaiting()); assertEquals(Set.of(pursuit.resultKey()), batchCoverage.dependencies());
            if (successor) assertEquals("DATED_HEAT_NO_LONGER_SUPPORTED", result.unknown().get(next.id()),
                    "a partial event is not evidence that its original leftover combustion survives");
            else assertEquals(1L, result.awaiting().get(bake.id().value()));
        }
    }

    @Test void partialMaterialCoverageSeparatesNineFeasibleEventsFromUnconfirmedSharedFuel() {
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var house = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var bake = RULES.production().require(BakeryRecipes.BREAD);
        var ovens = java.util.stream.IntStream.range(0, 10).mapToObj(index -> station("coverage_" + index,
                ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING)).toList();
        for (boolean unconfirmedSource : List.of(false, true)) {
            var held = batchStock(unconfirmedSource ? Map.of("minecraft:wheat", 30) : Map.of("minecraft:wheat", 30, "minecraft:oak_log", 9));
            var events = new ArrayList<ProductionMaterialWitness.Event>();
            var supplies = new ArrayList<ProductionMaterialWitness.Supply>();
            var requirements = new ArrayList<ProductionMaterialWitness.Requirement>();
            var transfers = new ArrayList<ProductionMaterialWitness.Transfer>();
            var producers = new HashMap<String, ProductionMaterialProgramme.Producer>();
            supplies.add(new ProductionMaterialWitness.Supply(ProductionMaterialWitness.Origin.STOCK, "minecraft:wheat", 30, 0, Optional.empty(), Optional.empty()));
            if (unconfirmedSource) {
                var source = new ProductionMaterialWitness.Event("fuel-source", "unbound:fuel", Optional.empty(), Optional.empty(), "minecraft:oak_log", 10, 10, 0, 0, 1);
                events.add(source); producers.put(source.id(), new ProductionMaterialProgramme.Unbound("NO_CURRENT_PRODUCER"));
                supplies.add(new ProductionMaterialWitness.Supply(ProductionMaterialWitness.Origin.PRODUCTION, "minecraft:oak_log", 10, 1, Optional.of(source.id()), Optional.empty()));
            } else supplies.add(new ProductionMaterialWitness.Supply(ProductionMaterialWitness.Origin.STOCK, "minecraft:oak_log", 10, 0, Optional.empty(), Optional.empty()));
            for (int index = 0; index < ovens.size(); index++) {
                var oven = ovens.get(index); String scope = oven.owner().subject().value();
                var event = new ProductionMaterialWitness.Event("bread-" + index, bake.id().value(), Optional.of(scope), Optional.of(scope),
                        FoodCatalog.BREAD, 1, 1, index + 1, index + 1, index + 2);
                events.add(event); producers.put(event.id(), new ProductionMaterialProgramme.Station(oven.owner().subject(), bake.id().value(), Optional.empty(), Optional.empty()));
                int material = requirements.size();
                requirements.add(new ProductionMaterialWitness.Requirement(ProductionMaterialWitness.Use.INPUT, "minecraft:wheat", 3, event.startsAt(), Optional.of(event.id()), Optional.of(scope)));
                requirements.add(new ProductionMaterialWitness.Requirement(ProductionMaterialWitness.Use.FUEL, "minecraft:oak_log", 1, event.startsAt(), Optional.of(event.id()), Optional.of(scope)));
                transfers.add(new ProductionMaterialWitness.Transfer(0, material, 3)); transfers.add(new ProductionMaterialWitness.Transfer(1, material + 1, 1));
            }
            var witness = new ProductionMaterialWitness("partial-coverage", events, supplies, requirements, transfers, List.of());
            var programme = new ProductionMaterialProgramme(STOCK, 0, Optional.empty(), witness, producers);
            var progress = new ProductionMaterialProgress(Optional.of(programme), Map.of(), Map.of(), true);
            var plan = new SettlementProductionPlan(guardEconomy(0).owner(), 1, Set.of(), Set.of(), List.of(), Map.of(), List.of(),
                    new SupplyPlanner.Plan(Map.of()), Map.of(), List.of(), List.of(), List.of(), List.of(), Optional.of(programme));
            var allocation = new ResourceAllocationState(Optional.of(plan), Map.of(), Map.of(), Set.of(), Map.of(), Map.of(), progress);
            var before = held.stock();
            var stock = new ResourceStockState(STOCK, before.revision(), before.resources(), before.sources(), before.controllers(), before.access(),
                    before.accessSequences(), before.operationSequences(), before.pending(), before.closed(), before.unattempted(), before.cold(),
                    before.stationUses(), before.nativeEffects(), before.extractions(), before.cargo(), before.mobile(), allocation);
            var input = new OwnedProductionDemand.Input(RULES, HOME, stock, held.stores(), List.of(), List.of(), house,
                    ovens, List.of(worker), Map.of(), List.of(), 0, new SupplyPlanningWindow(24000));
            var result = ProductionMaterialContinuation.assess(input, programme, List.of(),
                    Map.of(bake.id().value(), 10L, "unbound:fuel", 10L), Map.of());
            var coverage = result.coverageByProcess().get(bake.id().value());
            assertEquals(10, coverage.remaining()); assertEquals(0, coverage.boundOrders());
            assertEquals(unconfirmedSource ? 0 : 9, coverage.availableNow());
            assertEquals(0, coverage.confirmedWaiting()); assertEquals(unconfirmedSource ? 10 : 1, coverage.unknown());
            assertEquals(0, coverage.lost());
            assertEquals(10, result.coverage().stream().filter(event -> event.station().isPresent()).count());
        }
    }

    @Test void capturedIndexesDoNotHideChangedSourcesOrCompetingSlotOccupants() {
        var oven = station("indexed_repair", ProductionEquipment.FORGE, ProductionStationSpec.Capability.FABRICATION);
        var slot = new InventoryCustody.ContainerSlot(oven.station().containerId(), oven.station().maintenanceSlot().orElseThrow());
        var sword = weapon("minecraft:iron_sword", 100, slot);
        var axe = weapon("minecraft:iron_axe", 100, slot);
        var captured = batchStock(Map.of("minecraft:wheat", 12));
        var stores = new ArrayList<>(captured.stores());
        var continuation = new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPlanningContinuation();
        assertTrue(continuation.advance(() -> {
            assertTrue(OwnedProductionDemand.maintenanceStationAvailable(List.of(sword), oven.station(), sword.item()));
            assertFalse(OwnedProductionDemand.maintenanceStationAvailable(List.of(sword, axe), oven.station(), sword.item()),
                    "the target cannot conceal a second occupant of its own slot");
            var moved = weapon("minecraft:iron_axe", 100, new InventoryCustody.Actor(new SubjectId("resident:other")));
            assertTrue(OwnedProductionDemand.maintenanceStationAvailable(List.of(sword, moved), oven.station(), sword.item()));
            assertEquals(12, OwnedStockAvailability.stored(captured.stock(), stores).get("minecraft:wheat"));
            stores.clear();
            assertTrue(OwnedStockAvailability.stored(captured.stock(), stores).isEmpty(),
                    "mutable callers must not reuse the former source permissions");
            return true;
        }).orElseThrow());
    }
    @Test void resumedBakingKeepsTheUninterruptedPlanAndDoesNotSharePreparationWithDepletedStock() {
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var oven = station("resumed_baking", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var stocked = batchStock(Map.of("minecraft:wheat", 60, "minecraft:coal", 4));
        var input = new OwnedProductionDemand.Input(RULES, HOME, stocked.stock(), stocked.stores(), List.of(), List.of(), household,
                List.of(oven), List.of(worker), Map.of(FoodCatalog.BREAD, 20L), List.of(), 0, new SupplyPlanningWindow(24000));
        var expected = OwnedProductionDemand.calculateDomestic(input, SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
        var continuation = new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPlanningContinuation();
        Optional<OwnedProductionDemand.Result> resumed = Optional.empty();
        for (int visit = 0; visit < 64 && resumed.isEmpty(); visit++)
            resumed = continuation.advance(() -> OwnedProductionDemand.calculateDomestic(input, SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY));
        assertSameProductionOutcome(expected, resumed.orElseThrow());
        assertTrue(continuation.progress().visits() > 1, "exercise actual optimizer suspension");
        assertTrue(continuation.progress().preparationHits() > 0, "completed pure preparation survives suspension");

        var depleted = batchStock(Map.of("minecraft:wheat", 60));
        var current = new OwnedProductionDemand.Input(RULES, HOME, depleted.stock(), depleted.stores(), List.of(), List.of(), household,
                List.of(oven), List.of(worker), Map.of(FoodCatalog.BREAD, 20L), List.of(), 1, new SupplyPlanningWindow(24000));
        var next = new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPlanningContinuation();
        Optional<OwnedProductionDemand.Result> changed = Optional.empty();
        for (int visit = 0; visit < 64 && changed.isEmpty(); visit++)
            changed = next.advance(() -> OwnedProductionDemand.calculateDomestic(current, SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY));
        assertSameProductionOutcome(OwnedProductionDemand.calculateDomestic(current, SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY), changed.orElseThrow());
        assertTrue(changed.orElseThrow().workplaces().isEmpty(), "the previous invocation cannot lend exhausted fuel to a new order");
    }
    private static void assertSameProductionOutcome(OwnedProductionDemand.Result expected, OwnedProductionDemand.Result actual) {
        assertEquals(expected.requests(), actual.requests());
        assertEquals(expected.supply(), actual.supply());
        assertEquals(expected.chain(), actual.chain());
        assertEquals(expected.workplaces(), actual.workplaces());
        var first = expected.definition().orElseThrow().materialProgramme();
        var second = actual.definition().orElseThrow().materialProgramme();
        assertEquals(first.isPresent(), second.isPresent());
        if (first.isPresent()) {
            assertEquals(first.orElseThrow().witness().events(), second.orElseThrow().witness().events());
            assertEquals(first.orElseThrow().witness().transfers(), second.orElseThrow().witness().transfers());
            assertNotEquals(first.orElseThrow().query(), second.orElseThrow().query(), "independent captures retain their own query identity");
        }
    }
    private static final FrontierBootstrap BOOTSTRAP = FrontierBootstrapper.create(new WorldId("test:tool-demand"), 140);
    private static final FrontierRuleset RULES = FrontierRulesets.installed("frontier-v3-natural-resources-r41");
    private static final SubjectId HOME = BOOTSTRAP.settlements().getFirst().id(), STORE = new SubjectId("container:materials");
    private static final CanonicalOwnerId HOUSE = new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, HOME);
    private static final CanonicalOwnerId STOCK = new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME);
    private static final SurfaceAnchor FLOOR = new SurfaceAnchor(new BlockPosition(0, 64, 0));
    private static ProductionStationOwnerState station(String name, ProductionEquipment.Id equipment, ProductionStationSpec.Capability capability) {
        var spec = new ProductionStationSpec(new SubjectId("station:" + name), new SubjectId("facility:" + name), new SubjectId("container:" + name), equipment, capability,
                new ProductionStationSpec.WorkplaceId(name), FLOOR, new SurfaceAnchor(new BlockPosition(0, 64, 1)), FacilityFacing.NORTH, List.of(0, 1), 2,
                capability == ProductionStationSpec.Capability.WOODWORKING ? OptionalInt.empty() : OptionalInt.of(3),
                OptionalInt.of(capability == ProductionStationSpec.Capability.WOODWORKING ? 3 : 4));
        var registration = new WorldRegistration(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.WORLD_REGISTRATION, new SubjectId("world:test")), UUID.randomUUID(), 140, "a".repeat(64));
        return ProductionStationOwnerState.fresh(registration, HOME, spec);
    }
    private static OwnedProductionDemand.Result demand(Map<String, Integer> materials, ResourceCustody custody) {
        return demand(materials, custody, new EquipmentDemand("field", List.of(new ToolRequirement(ToolAbilities.TILL, 0, 1)), 1, 1, 10), false);
    }
    private static OwnedProductionDemand.Result demand(Map<String, Integer> materials, ResourceCustody custody, EquipmentDemand need, boolean futureCoal) {
        return demand(materials, custody, need, futureCoal, List.of());
    }
    private static OwnedProductionDemand.Result demand(Map<String, Integer> materials, ResourceCustody custody, EquipmentDemand need, boolean futureCoal,
            List<ExactEquipmentState> equipment) {
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var lots = new TreeMap<SubjectId, ResourceLot>(); var quantities = new TreeMap<SubjectId, Integer>();
        materials.forEach((kind, count) -> {
            var id = new SubjectId("lot:material-" + lots.size()); lots.put(id, new ResourceLot(id, HOME, kind, count, "finite-test-material", List.of())); quantities.put(id, count);
        });
        var account = new SubjectId("custody:materials");
        var ledger = new FungibleResourceLedger(lots, Map.of(), Map.of(account, new CustodyAccount(account, custody, quantities, Map.of())), Map.of());
        var stock = OwnedStockFixtures.fresh(STOCK, ledger, Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION)));
        var store = ContainerRecord.storage(STORE, HOME, 27, StorageBlockKind.BARREL, new ResourceStoragePolicy(
                new ShipmentEndpoint.Storage(HOME, STORE, FLOOR, Optional.empty(), FLOOR), ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE));
        var sources = futureCoal ? List.of(new SupplyPlanner.Process("test:coal-prospect", "minecraft:coal", 1, Map.of(), 0, Map.of(), 0,
                200, 200, 32, 200, Map.of(worker.id().value(), (long) RULES.residentLife().workTicks()))) : List.<SupplyPlanner.Process>of();
        return OwnedProductionDemand.calculate(new OwnedProductionDemand.Input(RULES, HOME, stock, List.of(store), List.of(need), equipment, household,
                List.of(station("forge", ProductionEquipment.FORGE, ProductionStationSpec.Capability.FABRICATION),
                        station("wood", ProductionEquipment.WOODWORKING, ProductionStationSpec.Capability.WOODWORKING),
                        station("smelt", ProductionEquipment.SMELTER, ProductionStationSpec.Capability.SMELTING)), List.of(worker), Map.of(), sources, 0, new SupplyPlanningWindow(RULES.residentLife().dayTicks())));
    }
    private static TimberProductionWitness timberQuote(SupplyPlanner.Process source, SubjectId worker) {
        var tree = new io.farfrontier.palemirror.frontier.v3.model.forestry.TreeReference(
                new io.farfrontier.palemirror.frontier.v3.model.forestry.TreeId(new UUID(0, 34)), 1,
                new io.farfrontier.palemirror.frontier.v3.model.forestry.ForestRegion(0, 0));
        return new TimberProductionWitness(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.FORESTRY, HOME),
                source.id(), source.product(), 0, worker, new SubjectId("item:local-axe"), source.product(), 1000,
                List.of(new TimberProductionWitness.Visit(tree, 0, source.maximumBatches(), source.labourTicks(source.maximumBatches()),
                        source.completionTicks(source.maximumBatches()))));
    }

    @Test void anAffordableProspectiveHarvestCanBePlannedWithoutAnySaleableStock() {
        String wheat = "minecraft:wheat";
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var stocks = batchStock(Map.of(FoodCatalog.BREAD, 64));
        var crop = new SupplyPlanner.Process(FieldSupplyCapacity.processId(HOME, ResourceSiteKind.WHEAT_FIELD), wheat, 1, Map.of(), 0, Map.of(), 0, 8, 8, 256, 8,
                Map.of(worker.id().value(), 4096L));
        var wear = List.of(new FiniteProductionCapacity.Limit(256, 256));
        var quote = new CultivationProductionWitness(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.CULTIVATION, HOME),
                ResourceSiteKind.WHEAT_FIELD, 0, 0, 0, Map.of(new SubjectId("site:prospective"), 1L), 1000,
                crop.labourCapacity(), List.of(new SupplyPlanner.OutputRelease(2048, 256)),
                List.of(new FiniteProductionCapacity.Limit(256, 2048)), new FiniteProductionCapacity(Map.of("item:hoe", 256L), wear),
                wear, List.of());
        var input = new OwnedProductionDemand.Input(RULES, HOME, stocks.stock(), stocks.stores(), List.of(), List.of(),
                household, List.of(), List.of(worker), Map.of(FoodCatalog.BREAD, 64L), List.of(crop), 0,
                new SupplyPlanningWindow(RULES.residentLife().dayTicks()))
                .withSourceWitnesses(Map.of(crop.id(), quote));
        var buyer = new SubjectId("settlement:prospective-buyer");
        var delivery = new io.farfrontier.palemirror.frontier.v3.model.market.DeliveryCost(new FixedScalar(10_000), 10);
        var lane = new TradeMarketPricing.Offer(new SubjectId("quote:future-wheat"), buyer, HOME, buyer, wheat, 16,
                new FixedScalar(10_000_000), delivery, true, 10, 0, 400);
        var qualifying = new TradeMarketPricing.ProspectiveExport(lane, new FixedScalar(100_000_000), 1_000_000_000L);
        var unfunded = new TradeMarketPricing.ProspectiveExport(lane, qualifying.deliveredCeiling(), 0);
        var market = io.farfrontier.palemirror.frontier.v3.model.supply.SourcingMarket.none();
        var noMarket = OwnedProductionDemand.calculate(input);
        var withBuyer = OwnedProductionDemand.calculate(input, market, Map.of(), OwnedProductionDemand.TimedSupply.EMPTY, List.of(qualifying));
        var withoutBudget = OwnedProductionDemand.calculate(input, market, Map.of(), OwnedProductionDemand.TimedSupply.EMPTY, List.of(unfunded));
        assertEquals(0, stocks.stock().resources().totalQuantity(HOME, wheat));
        assertTrue(withBuyer.rawShortfalls().getOrDefault(wheat, 0L) >= 16);
        assertEquals(noMarket.rawShortfalls(), withoutBudget.rawShortfalls());
        assertEquals(noMarket.supply().preferredPurchaseQuantities(), withBuyer.supply().preferredPurchaseQuantities());
        var food = HouseholdFoodDemand.calculate(RULES, List.of(worker), household, stocks.stock(), 0);
        assertTrue(OwnedCropDemand.read(RULES, food, withBuyer.rawShortfalls(), withBuyer.supply()).get(ResourceSiteKind.WHEAT_FIELD)
                > OwnedCropDemand.read(RULES, food, noMarket.rawShortfalls(), noMarket.supply()).get(ResourceSiteKind.WHEAT_FIELD));
    }

    @Test void bakeryCanQuoteFutureBreadOnlyAfterFeedingItsOwnHouseholds() {
        var baker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(baker.id()), RULES.residentLife());
        var oven = station("commercial", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var buyer = new SubjectId("settlement:bread-buyer");
        var freight = new io.farfrontier.palemirror.frontier.v3.model.market.DeliveryCost(FixedScalar.ZERO, 0);
        for (int grain : List.of(3, 30)) {
            var held = batchStock(Map.of("minecraft:wheat", grain, "minecraft:coal", 8));
            var input = new OwnedProductionDemand.Input(RULES, HOME, held.stock(), held.stores(), List.of(), List.of(),
                    household, List.of(oven), List.of(baker), Map.of(FoodCatalog.BREAD, 2L), List.of(), 0,
                    new SupplyPlanningWindow(RULES.residentLife().dayTicks()));
            var price = new FixedScalar(100_000_000L);
            var lane = new TradeMarketPricing.Offer(new SubjectId("quote:bakery"), buyer, HOME, buyer, FoodCatalog.BREAD, 4,
                    price, freight, true, 10, 0, input.window().ticks());
            var order = new TradeMarketPricing.ProspectiveExport(lane, price, 4 * price.raw());
            var result = OwnedProductionDemand.calculatePortfolio(input, SourcingMarket.none(), Map.of(),
                    OwnedProductionDemand.TimedSupply.EMPTY, List.of(order), 0);
            int promised = result.exportOrders().stream().mapToInt(o -> o.quantity()).sum();
            assertEquals(grain == 3 ? 0 : 4, promised);
            var execution = OwnedProductionDemand.calculateDomestic(input, SourcingMarket.none(), Map.of(),
                    OwnedProductionDemand.TimedSupply.EMPTY, List.of(order));
            assertEquals(promised, execution.exportOrders().stream().mapToInt(EconomicExportPlanning.SourceSale::quantity).sum(),
                    "foreground export work must protect the same household need without borrowing a standalone forecast");
            assertTrue(execution.independentFoodCapacity().isEmpty());
            assertEquals(0, held.stock().resources().totalQuantity(HOME, FoodCatalog.BREAD));
            if (promised > 0) {
                assertTrue(result.requests().stream().anyMatch(r ->
                        r.recipe().product().itemKind().equals(FoodCatalog.BREAD) && r.batches() >= promised + 2));
                var expiring = new TradeMarketPricing.Offer(lane.reference(), buyer, HOME, buyer, FoodCatalog.BREAD, 4,
                        price, freight, true, 10, 0, 2);
                var late = OwnedProductionDemand.calculatePortfolio(input, SourcingMarket.none(), Map.of(),
                        OwnedProductionDemand.TimedSupply.EMPTY, List.of(new TradeMarketPricing.ProspectiveExport(expiring, price, 4 * price.raw())), 0);
                assertTrue(late.exportOrders().isEmpty(), "grain and an empty oven cannot promise an immediate cargo");
            }
        }
    }
    @Test void aFundedPlankExportUsesActualTimberAndCarpentryCapacity() {
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var shop = station("export_planks", ProductionEquipment.WOODWORKING, ProductionStationSpec.Capability.WOODWORKING);
        var buyer = new SubjectId("settlement:buyer");
        String planks = "minecraft:oak_planks";
        var price = FixedScalar.whole(100);
        for (int logs : List.of(0, 2)) {
            var held = logs == 0 ? batchStock() : batchStock(Map.of("minecraft:oak_log", logs));
            var input = new OwnedProductionDemand.Input(RULES, HOME, held.stock(), held.stores(), List.of(), List.of(),
                    household, List.of(shop), List.of(worker), Map.of(), List.of(), 0,
                    new SupplyPlanningWindow(RULES.residentLife().dayTicks()));
            var lane = new TradeMarketPricing.Offer(new SubjectId("quote:timber"), buyer, HOME, buyer, planks, 12,
                    price, new DeliveryCost(FixedScalar.ZERO, 0), true, 10, 0, input.window().ticks());
            var order = new TradeMarketPricing.ProspectiveExport(lane, price, 12 * price.raw());
            var result = OwnedProductionDemand.calculatePortfolio(input, SourcingMarket.none(), Map.of(),
                    OwnedProductionDemand.TimedSupply.EMPTY, List.of(order), 0);
            int sold = result.exportOrders().stream().mapToInt(sale -> sale.quantity()).sum();
            assertEquals(4 * logs, sold);
            assertEquals(0, held.stock().resources().totalQuantity(HOME, planks));
            if (sold > 0) {
                assertTrue(result.requests().stream().anyMatch(request ->
                        request.recipe().product().itemKind().equals(planks) && request.batches() >= logs));
                var earlier = new TradeMarketPricing.Offer(lane.reference(), buyer, HOME, buyer, planks, lane.quantity(),
                        price, lane.delivery(), true, lane.deliveryTicks(), 0, lane.expires() / 2);
                var comparable = OwnedProductionDemand.calculatePortfolio(input, SourcingMarket.none(), Map.of(),
                        OwnedProductionDemand.TimedSupply.EMPTY, List.of(new TradeMarketPricing.ProspectiveExport(
                                earlier, price, 12 * price.raw(), order.requiredByTick())), 0);
                var receipt = result.exportOrders().getFirst();
                assertEquals(receipt.quantity(), comparable.exportOrders().getFirst().quantity());
                assertEquals(receipt.receiptTick(), comparable.exportOrders().getFirst().receiptTick(),
                        "changing the validity of an ample quote cannot delay an already feasible shipment");
            }
        }
    }

    @Test void stockingTargetAllowsSalesAfterLocalObligationsAreCovered() {
        String grain = "minecraft:wheat";
        var resident = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(resident.id()), RULES.residentLife());
        var stock = batchStock(Map.of(grain, 24, FoodCatalog.BREAD, 32));
        var input = new OwnedProductionDemand.Input(RULES, HOME, stock.stock(), stock.stores(), List.of(), List.of(),
                household, List.of(), List.of(resident), Map.of(FoodCatalog.BREAD, 2L, grain, 6L), List.of(), 0,
                new SupplyPlanningWindow(RULES.residentLife().dayTicks()));
        var plan = OwnedProductionDemand.calculatePortfolio(input, SourcingMarket.none(), Map.of(),
                OwnedProductionDemand.TimedSupply.EMPTY, List.of(), 0).supply();
        assertEquals(64, plan.reserves().get(grain).quantity());
        assertEquals(18, plan.economy().orElseThrow().saleableStock().get(grain));
    }
    @Test void timberExportReleasesWorkersWhenTheBuyerWithdrawsOrCannotReceiveInTime() {
        String timber = "minecraft:oak_log";
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var stock = batchStock(Map.of(FoodCatalog.BREAD, 64));
        var forest = new SupplyPlanner.Process("forest:trade", timber, 1, Map.of(), 0, Map.of(), 0, 8, 8, 32, 8,
                Map.of(worker.id().value(), 4096L));
        var input = new OwnedProductionDemand.Input(RULES, HOME, stock.stock(), stock.stores(), List.of(), List.of(),
                household, List.of(), List.of(worker), Map.of(FoodCatalog.BREAD, 64L), List.of(forest), 0,
                new SupplyPlanningWindow(RULES.residentLife().dayTicks()))
                .withSourceWitnesses(Map.of(forest.id(), timberQuote(forest, worker.id())));
        var buyer = new SubjectId("settlement:importer");
        var freight = new io.farfrontier.palemirror.frontier.v3.model.market.DeliveryCost(new FixedScalar(10_000), 10);
        var lane = new TradeMarketPricing.Offer(new SubjectId("quote:timber"), buyer, HOME, buyer, timber, 16,
                new FixedScalar(10_000_000), freight, true, 10, 0, 400);
        var offer = new TradeMarketPricing.ProspectiveExport(lane, new FixedScalar(100_000_000), 1_000_000_000L, 500);
        var supply = OwnedProductionDemand.TimedSupply.EMPTY;
        var domestic = OwnedProductionDemand.calculatePortfolio(input, SourcingMarket.none(), Map.of(), supply, List.of(), 0);
        var trading = OwnedProductionDemand.calculatePortfolio(input, SourcingMarket.none(), Map.of(), supply, List.of(offer), 0);
        assertTrue(domestic.sourceCapacity().getOrDefault(timber, 0) >= lane.quantity());
        var projected = trading.supply().economy().orElseThrow();
        var sale = projected.exports().stream().filter(item -> timber.equals(item.item())).findFirst().orElseThrow();
        assertEquals(16, sale.additionalProduction());
        assertEquals(0, projected.contractReceivables());
        assertEquals(domestic.supply().economy().orElseThrow().purchaseBudgets(), projected.purchaseBudgets());
        assertEquals(trading.rawShortfalls(), OwnedProductionDemand.calculatePortfolio(input, SourcingMarket.none(), Map.of(), supply, List.of(offer), 0).rawShortfalls());
        var longLane = new TradeMarketPricing.Offer(lane.reference(), buyer, HOME, buyer, timber, 16,
                lane.goods(), freight, true, input.window().ticks(), 0, 400);
        var longTrip = new TradeMarketPricing.ProspectiveExport(longLane, offer.deliveredCeiling(), offer.buyerCash(),
                input.window().ticks() + 500);
        var later = OwnedProductionDemand.calculatePortfolio(input, SourcingMarket.none(), Map.of(), supply, List.of(longTrip), 0);
        assertEquals(16, later.exportOrders().getFirst().quantity(), "the buyer can receive after the seller's production window");
        var loss = new TradeMarketPricing.Offer(lane.reference(), buyer, HOME, buyer, timber, 16,
                new FixedScalar(1), freight, true, 10, 0, 400);
        for (var alternatives : List.of(List.<TradeMarketPricing.ProspectiveExport>of(),
                List.of(new TradeMarketPricing.ProspectiveExport(lane, offer.deliveredCeiling(), offer.buyerCash(), 10)),
                List.of(new TradeMarketPricing.ProspectiveExport(lane, new FixedScalar(lane.goods().raw() - 1), offer.buyerCash(), 500)),
                List.of(new TradeMarketPricing.ProspectiveExport(loss, loss.goods(), offer.buyerCash(), 500)))) {
            var revised = OwnedProductionDemand.calculatePortfolio(input, SourcingMarket.none(), Map.of(), supply, alternatives, 0);
            assertEquals(domestic.rawShortfalls(), revised.rawShortfalls());
            assertTrue(revised.supply().economy().orElseThrow().exports().isEmpty());
        }
    }

    @Test void timberProceedsCanFinanceGrainOnlyAfterTheSaleAndBeforeTheNeedExpires() {
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var stocks = batchStock(Map.of(FoodCatalog.BREAD, 64));
        String grain = "minecraft:wheat", logs = "minecraft:oak_log";
        var source = new SupplyPlanner.Process("forest:exchange", logs, 1, Map.of(), 0, Map.of(), 0, 8, 8, 16, 8,
                Map.of(worker.id().value(), 4096L));
        var input = new OwnedProductionDemand.Input(RULES, HOME, stocks.stock(), stocks.stores(), List.of(), List.of(),
                household, List.of(), List.of(worker), Map.of(grain, 32L), List.of(source), 0, new SupplyPlanningWindow(24_000))
                .withSourceWitnesses(Map.of(source.id(), timberQuote(source, worker.id())));
        var neighbour = new SubjectId("settlement:grain-grower");
        var freight = new io.farfrontier.palemirror.frontier.v3.model.market.DeliveryCost(FixedScalar.ZERO, 0);
        var timber = new TradeMarketPricing.Offer(new SubjectId("quote:sale"), neighbour, HOME, neighbour, logs, 8,
                new FixedScalar(10_000_000), freight, true, 10, 0, 2_000);
        var order = new TradeMarketPricing.ProspectiveExport(timber, new FixedScalar(20_000_000), 80_000_000, 1_000);
        var production = OwnedProductionDemand.calculatePortfolio(input, SourcingMarket.none(), Map.of(),
                OwnedProductionDemand.TimedSupply.EMPTY, List.of(order), 0);
        var executable = OwnedProductionDemand.calculateDomestic(input, SourcingMarket.none(), Map.of(),
                OwnedProductionDemand.TimedSupply.EMPTY, List.of(order));
        assertFalse(executable.exportOrders().isEmpty(), "execution must retain feasible export work without waiting for an all-product forecast");
        assertTrue(executable.sourceCapacity().isEmpty(), "an executable export is not standalone free capacity");
        assertTrue(executable.pendingAssessments().contains("PORTFOLIO_OUTLOOK"));
        assertEquals(production.exportOrders().stream().mapToInt(EconomicExportPlanning.SourceSale::quantity).sum(),
                executable.exportOrders().stream().mapToInt(EconomicExportPlanning.SourceSale::quantity).sum());
        var wheat = new TradeMarketPricing.Offer(new SubjectId("quote:purchase"), HOME, neighbour, HOME, grain, 32,
                new FixedScalar(5_000_000), freight, true, 10, 0, 2_000);
        var expense = new io.farfrontier.palemirror.frontier.v3.model.market.DeliveryCost(new FixedScalar(12_000_000), 10);
        var immediate = new TradeMarketPricing.Offer(new SubjectId("quote:immediate"), neighbour, HOME, neighbour, logs,
                2, timber.goods(), expense, true, 10, 0, 2_000);
        var laterLoad = new TradeMarketPricing.Offer(timber.reference(), neighbour, HOME, neighbour, logs,
                8, timber.goods(), expense, true, 10, 0, 2_000);
        var datedOrder = new TradeMarketPricing.ProspectiveExport(laterLoad, order.deliveredCeiling(), order.buyerCash(), 1_000, 20);
        var release = List.of(new EconomicExportPlanning.SourceSale(datedOrder, 8, 25));
        var regular = new SupplyPlanner.Demand(8, 0, 0, 1_000, Set.of(), Optional.empty());
        assertEquals(OptionalLong.of(15), EconomicExchangePlanning.consolidationRelease(immediate, 2, 8, 80_000_000, 30,
                regular, 1_000, 0, release, 1));
        var urgent = new SupplyPlanner.Demand(8, 0, 0, 0, 20, Set.of(SupplyPlanner.Reason.CONSUMPTION_DEADLINE), Optional.empty(), 2);
        assertTrue(EconomicExchangePlanning.consolidationRelease(immediate, 2, 8, 80_000_000, 30,
                urgent, 1_000, 0, release, 1).isEmpty());
        assertTrue(EconomicExchangePlanning.consolidationRelease(immediate, 2, 8, 20_000_000, 30,
                regular, 1_000, 0, release, 1).isEmpty(), "no gain if only today's two units can be funded");
        var exchange = EconomicExchangePlanning.next(HOME, production.supply(), production.exportOrders(), List.of(wheat), 0).orElseThrow();
        var load=new ResourceConsumptionCommitment(new SubjectId("use:export-food"),timber.reference(),
                new CanonicalOwnerId(BOOTSTRAP.worldId(),CanonicalOwnerId.Kind.TRANSPORT,timber.organizer()),FoodCatalog.BREAD,2,
                Set.of(new ResourceCustody.Container(new SubjectId("container:export-food"))),ClaimPurpose.EXPEDITION_SUPPLY);
        var deferred=new TradeMarketPricing.Offer(timber.reference(),timber.buyer(),timber.seller(),timber.organizer(),
                timber.item(),timber.quantity(),timber.goods(),timber.delivery(),timber.collection(),timber.deliveryTicks(),0,timber.expires(),
                io.farfrontier.palemirror.frontier.v3.model.market.ProcurementSelection.Departure.DEFERRED).preparing(load,100);
        var deferredOrder=new TradeMarketPricing.ProspectiveExport(deferred,order.deliveredCeiling(),order.buyerCash(),order.requiredByTick());
        var beforeLoading=OwnedProductionDemand.calculatePortfolio(input,SourcingMarket.none(),Map.of(),
                OwnedProductionDemand.TimedSupply.EMPTY,List.of(deferredOrder),0);
        assertFalse(beforeLoading.exportOrders().isEmpty(),"qualified future dispatch must expose its finite source work");
        assertTrue(beforeLoading.exportOrders().stream().allMatch(sale->sale.receiptTick().isEmpty()),
                "cargo readiness alone cannot date a sale before provisions are ready");
        assertTrue(EconomicExchangePlanning.next(HOME,production.supply(),beforeLoading.exportOrders(),List.of(wheat),0).isEmpty());
        assertTrue(EconomicExchangePlanning.cycles(HOME,production.supply(),beforeLoading.exportOrders(),List.of(wheat),0,0).isEmpty());
        assertTrue(EconomicExchangePlanning.consolidationRelease(immediate,2,8,80_000_000,30,
                regular,1_000,0,beforeLoading.exportOrders(),1).isEmpty(),"an undated lot cannot postpone a ready shipment");
        assertThrows(IllegalArgumentException.class,()->new TradeMarketPricing.ProspectiveExport(
                deferred.withoutPreparation(),order.deliveredCeiling(),order.buyerCash(),order.requiredByTick()));
        assertEquals(80_000_000, production.supply().economy().orElseThrow().inquiryCash(0));
        assertEquals(0, production.supply().economy().orElseThrow().withExportOutlook(List.of()).inquiryCash(0));
        var later = new SupplyPlanner.Demand(32, 0, 0, 0, 0, Set.of(SupplyPlanner.Reason.CONSUMPTION_DEADLINE,
                SupplyPlanner.Reason.STOCK_REPLENISHMENT), Optional.empty(), 28);
        assertEquals(4, later.purchaseCapacityAt(exchange.arrivalTick(), 24_000));
        assertEquals(0, later.purchaseDeadline(5, 24_000));
        assertEquals(24_000, later.purchaseDeadline(4, 24_000));
        assertEquals(0, later.purchaseCapacityAt(24_001, 24_000));
        assertEquals(16, exchange.additionalUnits());
        assertEquals(80_000_000, exchange.invoice());
        assertTrue(exchange.receiptTick() >= 8 * 8 + 10);
        assertEquals(exchange.receiptTick() + 10, exchange.arrivalTick());
        assertEquals(0, production.supply().preferredPurchaseQuantities().getOrDefault(grain, 0L));
        assertTrue(EconomicExchangePlanning.next(HOME, production.supply(), List.of(), List.of(wheat), 0).isEmpty());
        var shortPurchase = new TradeMarketPricing.Offer(wheat.reference(), wheat.buyer(), wheat.seller(), wheat.organizer(),
                wheat.item(), wheat.quantity(), wheat.goods(), wheat.delivery(), wheat.collection(), wheat.deliveryTicks(), 0, 1);
        var conditional = EconomicExchangePlanning.next(HOME, production.supply(), production.exportOrders(),
                List.of(shortPurchase), 0).orElseThrow();
        assertTrue(conditional.purchaseRequiresNewQuote());
        var shortSale = new TradeMarketPricing.Offer(timber.reference(), timber.buyer(), timber.seller(), timber.organizer(),
                timber.item(), timber.quantity(), timber.goods(), timber.delivery(), timber.collection(), timber.deliveryTicks(), 0, 1);
        var expired = new EconomicExportPlanning.SourceSale(new TradeMarketPricing.ProspectiveExport(shortSale,
                order.deliveredCeiling(), order.buyerCash(), order.requiredByTick()), 8, conditional.receiptTick());
        assertTrue(EconomicExchangePlanning.next(HOME, production.supply(), List.of(expired), List.of(wheat), 0).isEmpty());
    }

    @Test void aSmallLocalSourceMustNotEraseTheUnfundedRemainderOfTheSameResourceNeed() {
        String wheat = "minecraft:wheat";
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var empty = batchStock(Map.of("minecraft:cobblestone", 1));
        var source = new SupplyPlanner.Process("field:finite", wheat, 1, Map.of(), 0, Map.of(), 0, 8, 8, 1, 8,
                Map.of(worker.id().value(), 4096L));
        var input = new OwnedProductionDemand.Input(RULES, HOME, empty.stock(), empty.stores(), List.of(), List.of(),
                household, List.of(), List.of(worker), Map.of(wheat, 64L), List.of(source), 0,
                new SupplyPlanningWindow(RULES.residentLife().dayTicks()));
        var selected = OwnedProductionDemand.calculate(input);
        var uncovered = selected.supply().require(wheat).purchase()
                - selected.supply().preferredPurchaseQuantities().getOrDefault(wheat, 0L);
        assertTrue(uncovered > 1, () -> diagnostic(selected));
        assertTrue(selected.rawShortfalls().getOrDefault(wheat, 0L) >= uncovered,
                () -> "source discovery must retain the uncovered need: " + diagnostic(selected));
        assertTrue(selected.chain().stream().filter(process -> process.product().equals(wheat))
                .mapToLong(process -> process.batches()).sum() <= 1, "the extra request must not manufacture source capacity");
    }

    @Test void exhaustedFarmingCanRenewFromTimberWithoutStoneIronOrFuel() {
        var selected = demand(Map.of("minecraft:oak_log", 2, "minecraft:stick", 2), new ResourceCustody.Container(STORE));
        assertTrue(selected.requests().stream().anyMatch(request -> request.recipe().product().itemKind().equals("minecraft:wooden_hoe")),
                "a field must have a renewable tool path before mineral extraction exists");
        assertTrue(selected.requests().stream().anyMatch(request -> request.recipe().product().itemKind().equals("minecraft:oak_planks") && request.inputsReady()));
        assertEquals(0L, selected.rawShortfalls().getOrDefault("minecraft:iron_ingot", 0L));
        assertEquals(0L, selected.rawShortfalls().getOrDefault("minecraft:cobblestone", 0L));
        var misplaced = demand(Map.of("minecraft:oak_log", 2, "minecraft:stick", 2), new ResourceCustody.Actor(new SubjectId("resident:unavailable")));
        assertFalse(misplaced.requests().stream().anyMatch(request -> request.inputsReady()), "other custody cannot back an immediate manufacturing input");
    }
    @Test void aBackedSupplierCanReplaceAnUnusableDomesticFuelWithoutDelayingAlreadyBackedBaking() {
        String directFuel = "minecraft:acacia_log";
        String alternate = "minecraft:oak_planks";
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var oven = station("alternative_fuel", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var forest = new SupplyPlanner.Process("forest:late", directFuel, 1, Map.of(), 0, Map.of(), 0,
                3 * RULES.residentLife().dayTicks(), 30, 8, 10);
        var offer = new io.farfrontier.palemirror.frontier.v3.model.supply.SourcingMarket.Offer("ready-fuel", alternate, 12, 2, 2, 30, 3, 3);
        var market = new io.farfrontier.palemirror.frontier.v3.model.supply.SourcingMarket(27, 0, Map.of(), List.of(offer));
        var empty = batchStock(Map.of("minecraft:wheat", 3));
        var input = new OwnedProductionDemand.Input(RULES, HOME, empty.stock(), empty.stores(), List.of(), List.of(),
                household, List.of(oven), List.of(worker), Map.of(FoodCatalog.BREAD, 1L), List.of(forest),
                0, new SupplyPlanningWindow(RULES.residentLife().dayTicks()));

        var proposed = OwnedProductionDemand.calculatePortfolio(input, market, Map.of(),
                OwnedProductionDemand.TimedSupply.EMPTY, List.of(), 1_000);
        assertEquals(1_000L, proposed.supply().economy().orElseThrow().contractReceivables());
        assertTrue(proposed.supply().economy().orElseThrow().purchaseBudgets().values().stream().mapToLong(Long::longValue).sum() <= 27,
                "money promised by a pending sale is not an available purchase budget");
        assertTrue(proposed.supply().preferredPurchaseQuantities().getOrDefault(alternate, 0L) > 0);
        assertFalse(proposed.supply().preferredPurchaseQuantities().containsKey(directFuel));
        assertTrue(proposed.supply().preferredPurchaseSpending().values().stream().mapToLong(Long::longValue).sum() <= 27);
        assertEquals(1L, proposed.supply().require(FoodCatalog.BREAD).production(), "the dated recipe is selected, while its fuel is still in transit");
        assertTrue(proposed.requests().stream().noneMatch(OwnedProductionDemand.Request::inputsReady), "quoted fuel cannot make the current operation ready");

        var held = batchStock(Map.of("minecraft:wheat", 3, directFuel, 8));
        var backed = new OwnedProductionDemand.Input(RULES, HOME, held.stock(), held.stores(), List.of(), List.of(),
                household, List.of(oven), List.of(worker), Map.of(FoodCatalog.BREAD, 1L), List.of(forest),
                0, new SupplyPlanningWindow(RULES.residentLife().dayTicks()));
        // A cheaper replacement may be rational at equal service, but it must
        // not displace food that can already be made before its arrival.
        var local = OwnedProductionDemand.calculate(backed, SourcingMarket.none(), Map.of());
        long firstMeal = local.workplaces().stream().flatMap(place -> place.releases().stream())
                .mapToLong(ProductionWorkplace.Release::releasedAtTick).min().orElseThrow();
        var protectedInput = new OwnedProductionDemand.Input(RULES, HOME, held.stock(), held.stores(), List.of(), List.of(),
                household, List.of(oven), List.of(worker), Map.of(FoodCatalog.BREAD, 1L), List.of(forest),
                0, backed.window(), Map.of(), ProductionCommitments.NONE.protectUrgent(List.of(
                        new EconomicCoverageFloor(FoodCatalog.BREAD, 1, firstMeal, 0))));
        var lateOffer = new SourcingMarket.Offer("late-fuel", alternate, 12, 2, 2,
                firstMeal, 3, 3);
        var ready = OwnedProductionDemand.calculate(protectedInput, new SourcingMarket(27, 0, Map.of(), List.of(lateOffer)), Map.of());
        assertTrue(ready.requests().stream().anyMatch(value -> value.recipe().id().equals(BakeryRecipes.BREAD) && value.inputsReady()),
                () -> diagnostic(ready));
        assertFalse(ready.supply().preferredPurchaseQuantities().containsKey(alternate), () -> diagnostic(ready));
    }
    @Test void aPreviouslyChosenPaidArrivalDoesNotCreateAnotherHouseholdDemand() {
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var oven = station("paid_arrival", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var held = batchStock(Map.of("minecraft:coal", 1));
        var input = new OwnedProductionDemand.Input(RULES, HOME, held.stock(), held.stores(), List.of(), List.of(),
                household, List.of(oven), List.of(worker), Map.of(FoodCatalog.BREAD, 8L), List.of(),
                0, new SupplyPlanningWindow(RULES.residentLife().dayTicks()));
        var additional = new SourcingMarket(1000, 0, Map.of(), List.of(new SourcingMarket.Offer(
                "trade:additional-bread", FoodCatalog.BREAD, 64, 1, 1, 100, 0)));
        var paid = new OwnedProductionDemand.TimedSupply(Set.of(), Map.of(),
                Map.of(FoodCatalog.BREAD, List.of(new SupplyPlanner.Arrival(5, 100))));
        var accepted = OwnedProductionDemand.calculateDomestic(input, additional, Map.of(), paid);
        assertTrue(accepted.sourcingSelections().stream().anyMatch(value -> value.item().equals(FoodCatalog.BREAD)),
                "exercise an additional purchase alongside the captured paid arrival");
        assertTrue(accepted.coverage().orElseThrow().quantities().getOrDefault(FoodCatalog.BREAD, 0L) <= 8,
                "paid arrivals cannot increase the household's requested consumption");
        assertEquals(0L, accepted.rawShortfalls().getOrDefault(FoodCatalog.BREAD, 0L),
                "the paid and additional arrivals cover eight meals, without an invented shortage");
    }
    @Test void deferredFuelInquiryAndAddedProvisionsCannotInventExecutableInputs() {
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var oven = station("conditional", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var held = batchStock(Map.of("minecraft:wheat", 6));
        var input = new OwnedProductionDemand.Input(RULES, HOME, held.stock(), held.stores(), List.of(), List.of(),
                household, List.of(oven), List.of(worker), Map.of(FoodCatalog.BREAD, 1L), List.of(),
                0, new SupplyPlanningWindow(RULES.residentLife().dayTicks()));
        var fuel = new SourcingMarket.Offer("test:conditional-fuel", "minecraft:oak_planks", 12, 2, 2, 30,
                io.farfrontier.palemirror.frontier.v3.model.supply.LotTransportCost.fixed(12, 3, 3),
                io.farfrontier.palemirror.frontier.v3.model.market.ProcurementSelection.Departure.DEFERRED, Optional.of(HOME));
        var selected = OwnedProductionDemand.calculatePortfolio(input, new SourcingMarket(27, 0, Map.of(), List.of(fuel)),
                Map.of(), OwnedProductionDemand.TimedSupply.EMPTY, List.of(), 0);
        assertTrue(selected.sourcingSelections().isEmpty(), "a deferred source is not an admitted physical acquisition");
        assertTrue(selected.quotingSupply().require("minecraft:oak_planks").purchase() > 0, "the unmet fuel remains discoverable without an order");
        var provisions = new OwnedProductionDemand.Input(RULES, HOME, held.stock(), held.stores(), List.of(), List.of(),
                household, List.of(oven), List.of(worker), Map.of(FoodCatalog.BREAD, 2L), List.of(),
                0, input.window());
        var projected = OwnedProductionDemand.projectExecution(provisions, selected, Map.of(), OwnedProductionDemand.TimedSupply.EMPTY).demand();
        assertEquals(selected.sourcingSelections(), projected.sourcingSelections());
        assertEquals(0L, projected.supply().economy().map(plan -> plan.purchaseBudgets().values().stream().mapToLong(Long::longValue).sum()).orElse(0L),
                "revising provisions cannot finance a deferred source or invent an executable purchase");
        assertEquals(2L, projected.targets().get(FoodCatalog.BREAD));
        assertTrue(projected.supply().preferredPurchaseQuantities().isEmpty());
        assertEquals(0, projected.supply().require(FoodCatalog.BREAD).production());
        assertTrue(projected.requests().stream().noneMatch(OwnedProductionDemand.Request::inputsReady));
        assertEquals(6, held.stock().resources().totalQuantity(HOME, "minecraft:wheat"), "planning and projection cannot consume physical grain");
    }
    @Test void oneKnownCoalDoesNotCoverTheRestOfAnOvenBatchOrTriggerAProspectForWheat() {
        String coal = "minecraft:coal", iron = "minecraft:raw_iron", grain = "minecraft:wheat";
        var heat = new OwnedProductionDemand.FuelProspect(320L, Map.of(coal, 1L), Map.of(coal, 1600L));
        var order = Map.of(grain, 100L, iron, 2L);
        assertEquals(Set.of(coal, iron), OwnedMiningSourceSelection.wantedProducts(
                Set.of(coal, iron), order, Map.of(coal, 1L, iron, 1L), heat));
        assertTrue(OwnedMiningSourceSelection.wantedProducts(
                Set.of(coal, iron), order, Map.of(coal, 2L, iron, 2L), heat).isEmpty());
    }
    @Test void scoutingForHeatRequiresGrainAndDoesNotCreditUnharvestedFuel() {
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var oven = station("scouting", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        for (boolean grain : List.of(false, true)) {
            var held = grain ? batchStock(Map.of("minecraft:wheat", 6)) : batchStock();
            var input = new OwnedProductionDemand.Input(RULES, HOME, held.stock(), held.stores(), List.of(), List.of(),
                    household, List.of(oven), List.of(worker), Map.of(FoodCatalog.BREAD, 2L), List.of(),
                    0, new SupplyPlanningWindow(RULES.residentLife().dayTicks()));
            var plan = OwnedProductionDemand.calculatePortfolio(input, new SourcingMarket(0, 0, Map.of(), List.of()),
                    Map.of(), OwnedProductionDemand.TimedSupply.EMPTY, List.of(), 0);
            var food = plan.foodOutlook().orElseThrow();
            assertEquals(0, food.localBreadWithStock());
            assertEquals(grain, food.fuelProspect().additionalHeat() > 0);
        }
    }
    @Test void anOutlookLooksForFuelBeforeTheOvensAreShortAndCountsFuelInStore() {
        var ahead = FrontierRulesets.withFuelOutlook(RULES, "test-fuel-outlook");
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var oven = station("outlook", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var heat = new HashMap<String, Long>();
        for (var policy : List.of(RULES, ahead)) for (int coal : new int[]{0, 1, 64}) {
            var held = coal == 0 ? batchStock() : batchStock(Map.of("minecraft:coal", coal));
            var input = new OwnedProductionDemand.Input(policy, HOME, held.stock(), held.stores(), List.of(), List.of(),
                    household, List.of(oven), List.of(worker), Map.of(FoodCatalog.BREAD, 2L), List.of(),
                    0, new SupplyPlanningWindow(RULES.residentLife().dayTicks()));
            heat.put((policy == ahead) + "/" + coal, OwnedProductionDemand.calculatePortfolio(input, new SourcingMarket(0, 0, Map.of(), List.of()),
                    Map.of(), OwnedProductionDemand.TimedSupply.EMPTY, List.of(), 0).foodOutlook().orElseThrow().fuelProspect().additionalHeat());
        }
        assertEquals(0L, heat.get("false/0"), "without grain today the earlier rules look for nothing");
        assertTrue(heat.get("true/0") > 1_600, "two weeks of baking are not covered");
        assertEquals(heat.get("true/0") - 1_600, heat.get("true/1"));
        assertEquals(0L, heat.get("true/64"), "fuel in store covers the outlook");
    }
    @Test void tripFoodNeedsAnIndependentFiniteChainButMayUseAFutureLocalHarvest() {
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var oven = station("independent", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var held = batchStock(Map.of("minecraft:oak_log", 10));
        var candidate = new SourcingMarket.Offer("test:grain-for-food", "minecraft:wheat", 20, 1, 1, 30,
                io.farfrontier.palemirror.frontier.v3.model.supply.LotTransportCost.fixed(20, 0, 0),
                io.farfrontier.palemirror.frontier.v3.model.market.ProcurementSelection.Departure.DEFERRED, Optional.of(HOME));
        for (boolean futureHarvest : new boolean[]{false, true}) {
            var sources = futureHarvest ? List.of(new SupplyPlanner.Process("test:local-harvest", "minecraft:wheat", 3,
                    Map.of(), 0, Map.of(), 0, 100, 100, 2, 1)) : List.<SupplyPlanner.Process>of();
            var input = new OwnedProductionDemand.Input(RULES, HOME, held.stock(), held.stores(), List.of(), List.of(),
                    household, List.of(oven), List.of(worker), Map.of(FoodCatalog.BREAD, 1L), sources,
                    0, new SupplyPlanningWindow(RULES.residentLife().dayTicks()));
            var result = OwnedProductionDemand.calculatePortfolio(input, new SourcingMarket(20, 0, Map.of(), List.of(candidate)),
                    Map.of(), OwnedProductionDemand.TimedSupply.EMPTY, List.of(), 0);
            assertEquals(futureHarvest ? 2L : 0L, result.independentFoodCapacity().get(FoodCatalog.BREAD),
                    "the trip's own grain cannot feed its preparation; a finite local future harvest can");
            var outlook = result.foodOutlook().orElseThrow();
            assertEquals(0, outlook.sourceOnlyBread(), "even the local harvest needs the existing logs");
            assertEquals(futureHarvest ? 2 : 0, outlook.localBreadWithStock());
            assertEquals(0, held.stock().resources().totalQuantity(HOME, FoodCatalog.BREAD));
        }
    }
    @Test void aFullAcceptedHouseholdMinimumCannotBeClippedToTodaysSmallerTarget() {
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var held = batchStock(Map.of(FoodCatalog.BREAD, 6));
        var commitments = ProductionCommitments.NONE.protectUrgent(List.of(new EconomicCoverageFloor(FoodCatalog.BREAD, 10, 100, 0)));
        var input = new OwnedProductionDemand.Input(RULES, HOME, held.stock(), held.stores(), List.of(), List.of(), household,
                List.of(), List.of(worker), Map.of(FoodCatalog.BREAD, 1L), List.of(), 0, new SupplyPlanningWindow(24000), Map.of(), commitments);
        var selected = OwnedProductionDemand.calculateDomestic(input, SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
        var coverage = selected.coverage().orElseThrow();
        assertEquals(10, coverage.obligations().stream().mapToLong(DomesticProductionCoverage.Obligation::required).sum());
        assertFalse(coverage.obligationsCovered(), "six held loaves cannot witness an accepted minimum of ten");
        assertTrue(selected.requests().isEmpty());
        var market = new SourcingMarket(1_000, 0, Map.of(), List.of(new SourcingMarket.Offer("confirmed-bread",
                FoodCatalog.BREAD, 4, 1, 1, 20, 0)));
        var supplied = OwnedProductionDemand.calculateDomestic(input, market, Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
        assertTrue(supplied.coverage().orElseThrow().obligationsCovered());
        assertEquals(4, supplied.sourcingSelections().stream().mapToLong(SourcingMarket.Selection::quantity).sum());
        assertTrue(supplied.targets().get(FoodCatalog.BREAD) >= 10, "execution must retain the same full consumer obligation");
        var execution = OwnedProductionDemand.projectExecution(input, supplied, Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
        assertTrue(execution.demand().targets().get(FoodCatalog.BREAD) >= 10,
                "physical re-netting cannot overwrite the accepted floor with the smaller current target");
        assertEquals(6, held.stock().resources().totalQuantity(HOME, FoodCatalog.BREAD));
    }

    @Test void anUnsuppliedStationOrderCannotHideAGenuineRecoveryPurchase() {
        String product = "minecraft:oak_planks";
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var bench = station("recovery_planks", ProductionEquipment.WOODWORKING, ProductionStationSpec.Capability.WOODWORKING);
        var order = new StationSupplyOrder(bench.owner(), 1, new ProductionRecipe.Id("pale_mirror:oak_planks"),
                1, Map.of("minecraft:oak_log", 1), Optional.empty(), new SubjectId("lot:recovery-planks"));
        var staged = bench.prepared(order).apply(bench);
        var empty = batchStock();
        var offer = new io.farfrontier.palemirror.frontier.v3.model.supply.SourcingMarket.Offer("real-supplier", product, 4, 10, 10, 400, 5, 5);
        var market = new io.farfrontier.palemirror.frontier.v3.model.supply.SourcingMarket(45, 0, Map.of(), List.of(offer));
        var input = new OwnedProductionDemand.Input(RULES, HOME, empty.stock(), empty.stores(), List.of(), List.of(), household,
                List.of(staged), List.of(worker), Map.of(product, 4L), List.of(), 0, new SupplyPlanningWindow(RULES.residentLife().dayTicks()));
        var result = OwnedProductionDemand.calculate(input, market, Map.of());
        assertEquals(4L, result.supply().preferredPurchaseQuantities().getOrDefault(product, 0L));
        assertEquals(45L, result.supply().preferredPurchaseSpending().getOrDefault(product, 0L));
        assertEquals(0, empty.stock().resources().totalQuantity(HOME, product));
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void aPreparedRepairCompetesForItsRealMaterialRatherThanErasingTheToolDeficit(boolean supplied) {
        var rules = FrontierRulesets.installed("frontier-v3-natural-twelve-r43");
        var f = batchStock(supplied ? Map.of("minecraft:spruce_planks", 1) : Map.of("minecraft:coal", 1));
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), rules.residentLife());
        var forge = station("prepared_repair_service", ProductionEquipment.FORGE, ProductionStationSpec.Capability.FABRICATION);
        var target = new ExactItemStack(new SubjectId("item:prepared-repair"), HOME, "minecraft:wooden_hoe", 1,
                new InventoryCustody.ContainerSlot(f.stores().getFirst().id(), 20), new ItemCondition(59, 58));
        var gear = ExactEquipmentState.fresh(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.EXACT_CUSTODY, target.id()), target, Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION)));
        var recipe = rules.production().recipes().stream().filter(value -> value.outcome() instanceof ProductionRecipeOutcome.Repair
                && value.product().itemKind().equals(target.itemKind())).findFirst().orElseThrow();
        var order = new StationSupplyOrder(forge.owner(), 1, recipe.id(), 1, Map.of("minecraft:spruce_planks", 1), Optional.of(target), target.id());
        forge = forge.prepared(order).apply(forge);
        var needs = List.of(new EquipmentDemand("field", List.of(new ToolRequirement(ToolAbilities.TILL, 0, 1)), 1, 20, 100));
        var input = new OwnedProductionDemand.Input(rules, HOME, f.stock(), f.stores(), needs, List.of(gear), household,
                List.of(forge), List.of(worker), Map.of(), List.of(), 0, new SupplyPlanningWindow(24000));
        var selected = OwnedProductionDemand.calculateDomestic(input, SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
        assertFalse(selected.toolDeficits().isEmpty(), "an unexecuted repair must not remove the physical tool deficit before selection");
        assertEquals(supplied, selected.requests().stream().anyMatch(value -> value.maintenance().filter(target::equals).isPresent())
                || selected.definition().orElseThrow().completions().stream().anyMatch(value -> value.preparation().filter(order::equals).isPresent()),
                () -> diagnostic(selected));
        assertEquals(58, gear.item().condition().damage());

    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void loadedRepairMaterialSurvivesBreadReplanningOnlyWhileStillUseful(boolean needed) {
        var rules = FrontierRulesets.installed("frontier-v3-natural-twelve-r43");
        String board = "minecraft:spruce_planks";
        var f = batchStock(Map.of(board, 1, "minecraft:coal", 1, "minecraft:wheat", 6));
        var person = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(person.id()), rules.residentLife());
        var forge = station("loaded_repair", ProductionEquipment.FORGE, ProductionStationSpec.Capability.FABRICATION);
        var oven = station("loaded_oven", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var home = guardEconomy(0);
        var target = new ExactItemStack(new SubjectId("item:loaded-repair"), HOME, "minecraft:wooden_hoe", 1,
                new InventoryCustody.ContainerSlot(f.stores().getFirst().id(), 20), new ItemCondition(59, 58));
        var gear = ExactEquipmentState.fresh(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.EXACT_CUSTODY, target.id()),
                target, Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION)));
        var needs = List.of(new EquipmentDemand("field", List.of(new ToolRequirement(ToolAbilities.TILL, 0, 1)), 1, 20, 100));
        var window = new SupplyPlanningWindow(24000);
        var start = OwnedProductionDemand.calculate(new OwnedProductionDemand.Input(rules, HOME, f.stock(), f.stores(), needs,
                List.of(gear), household, List.of(forge), List.of(person), Map.of(), List.of(), 0, window));
        var first = SettlementProductionPlanning.choose(rules, home, f.stock(), f.stores(), List.of(gear), List.of(person),
                household, List.of(forge), List.of(), start, 0);
        var repair = first.step(forge.owner()).orElseThrow().preparation().orElseThrow();
        assertEquals(Optional.of(target), repair.maintenance());
        var staged = forge.prepared(repair).apply(forge);
        var stock = f.stock().apply(new ResourceAllocationChanged(STOCK, new OwnerOperationId(home.owner(),
                OwnerOperationId.Kind.RESOURCE_ALLOCATE, first.sequence()), first));
        var source = stock.resources().accounts().values().iterator().next();
        var actor = new ResourceCustody.Actor(person.id());
        var account = new SubjectId("custody:hoe-courier");
        var lots = Map.of(stock.resources().lots().values().stream().filter(lot -> lot.itemKind().equals(board)).findFirst().orElseThrow().id(), 1);
        var courier = new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.LOGISTICS, HOME);
        var acquire = new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, person.id()),
                new OwnerOperationId(courier, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.COURIER, new SubjectId("work:hoe-delivery"),
                        ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.COURIER).interruption()),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var input = forge.station().custody(ActorContainerItemOrder.StationPort.INPUT);
        var use = new EconomicResourceUse(target.id(), forge.owner(), input, board);
        var take = new ActorContainerItemOrder(acquire.successor().activityOwnerId(), person.id(), ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(source.id(), source.custody(), account, actor, Optional.empty(), board, lots),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(f.stores().getFirst().id()), FLOOR, new ActorItemSlot.Pocket(0), 1, 1);
        var ledger = stock.resources().transferActorOrderCold(take);
        var carried = new ResourceStockState(stock.owner(), stock.revision(), ledger, stock.sources(), stock.controllers(), stock.access(),
                stock.accessSequences(), stock.operationSequences(), stock.pending(), stock.closed(), stock.unattempted(), stock.cold(),
                stock.stationUses(), stock.nativeEffects(), stock.extractions(), stock.cargo(), stock.mobile(), stock.allocations());
        var place = new ActorContainerItemOrder(take.ownerId(), person.id(), ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(account, actor, ContainerResourceAccounts.id(input), input, Optional.empty(), board, lots),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(forge.station(), ActorContainerItemOrder.StationPort.INPUT),
                FLOOR, new ActorItemSlot.Pocket(0), 2, 1);
        var delivery = new LogisticsJob(acquire, forge.owner(), new SubjectId("delivery:hoe"), new LogisticsJob.Materials(new CargoTrip(take, place)),
                LogisticsJob.Phase.TO_DESTINATION, FLOOR, Optional.empty(), 2, Optional.of(use));
        var current = new OwnedProductionDemand.Input(rules, HOME, carried, f.stores(), needed ? needs : List.of(), List.of(gear),
                household, List.of(staged, oven), List.of(person), Map.of(FoodCatalog.BREAD, 2L), List.of(), 1, window)
                .withMaterialTransits(List.of(new ProductionMaterialTransit(acquire.successor(), place)));
        var next = OwnedProductionDemand.calculate(current);
        var economy = new SettlementEconomyState(home.owner(), home.revision(), home.permissions(), home.guardTarget(),
                home.offerSequence(), home.pending(), home.lastSettled(), Optional.of(first), first.sequence());
        var plan = SettlementProductionPlanning.choose(rules, economy, carried, f.stores(), List.of(gear), List.of(person), household,
                List.of(staged, oven), List.of(delivery), next, 1);
        var accepted = carried.apply(new ResourceAllocationChanged(STOCK, new OwnerOperationId(home.owner(),
                OwnerOperationId.Kind.RESOURCE_ALLOCATE, plan.sequence()), plan));
        assertTrue(plan.step(oven.owner()).isPresent());
        assertFalse(accepted.allocations().acceptsPreparation(repair));
        assertEquals(needed, accepted.allocations().retainsDelivery(use));
        assertEquals(needed, staged.withdrawUnbacked(accepted.allocations()).isEmpty());
        assertFalse(StationSupplyPlanning.maintenanceBacked(accepted, gear));
        assertTrue(plan.operationAdmission(repair).isEmpty());
        var receiver = ProductionDeliveryContinuations.retain(rules, accepted, List.of(), List.of(delivery), next, List.of(gear));
        assertEquals(needed, receiver.stream().anyMatch(step -> step.id().equals(target.id())
                && step.phase() == SettlementProductionPlan.Phase.RESTOCK));
        assertTrue(ProductionDeliveryContinuations.retain(rules, accepted, List.of(), List.of(delivery), next, List.of()).isEmpty());
        assertTrue(ProductionDeliveryContinuations.retain(rules, accepted, List.of(), List.of(), next, List.of(gear)).isEmpty());
        assertEquals(1, accepted.resources().totalQuantity(HOME, board));
        assertEquals(0, accepted.allocations().available(board, Optional.empty()));
        var prior = plan;
        for (long tick = 2; tick <= 4; tick++) {
            var repeated = new OwnedProductionDemand.Input(rules, HOME, accepted, f.stores(), needed ? needs : List.of(),
                    List.of(gear), household, List.of(staged, oven), List.of(person), Map.of(FoodCatalog.BREAD, 2L), List.of(), tick, window)
                    .withMaterialTransits(List.of(new ProductionMaterialTransit(acquire.successor(), place)));
            var renewed = OwnedProductionDemand.calculate(repeated);
            var currentEconomy = new SettlementEconomyState(home.owner(), home.revision(), home.permissions(), home.guardTarget(),
                    home.offerSequence(), home.pending(), home.lastSettled(), Optional.of(prior), prior.sequence());
            prior = SettlementProductionPlanning.choose(rules, currentEconomy, accepted, f.stores(), List.of(gear), List.of(person),
                    household, List.of(staged, oven), List.of(delivery), renewed, tick);
            accepted = accepted.apply(new ResourceAllocationChanged(STOCK, new OwnerOperationId(home.owner(),
                    OwnerOperationId.Kind.RESOURCE_ALLOCATE, prior.sequence()), prior));
            assertEquals(needed, accepted.allocations().retainsDelivery(use), "a new sequence alone cannot settle the retained trip");
            assertTrue(prior.operationAdmission(repair).isEmpty());
            assertEquals(lots, accepted.resources().accounts().get(account).lotQuantities());
            assertEquals(0, accepted.allocations().available(board, Optional.empty()));
        }
    }

    @ParameterizedTest @CsvSource({"47,2,10,600,false,2", "47,1,10,600,false,1", "1,2,10,600,false,0",
            "47,2,1,65,false,1", "47,2,10,600,true,2", "47,3,10,600,false,3", "47,4,10,600,false,4", "47,4,10,600,true,4", "47,4,2,130,false,2"})
    void distinctRestorationTargetsCanShareOneMaterialFamily(int reserve, int cobble, int places, long wear,
            boolean reversed, int expectedRepairs) {
        var rules = FrontierRulesets.installed("frontier-v3-natural-twelve-r43");
        var workers = BOOTSTRAP.settlements().getFirst().residents().stream().limit(24)
                .map(value -> HumanPopulation.initialProfile(BOOTSTRAP, value, 0)).toList();
        var household = SettlementActivityState.fresh(HOUSE, workers.stream().map(ResidentProfile::id).toList(), rules.residentLife());
        var forge = station("reserve_forge", ProductionEquipment.FORGE, ProductionStationSpec.Capability.FABRICATION);
        var oven = station("reserve_oven", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var stock = batchStock(Map.of("minecraft:cobblestone", cobble, "minecraft:stick", 2, "minecraft:wheat", 76,
                "minecraft:coal", 1, "minecraft:oak_planks", 40));
        var items = new ArrayList<ExactEquipmentState>();
        for (int i = 0; i < reserve; i++) {
            var item = new ExactItemStack(new SubjectId("item:reserve-" + i), HOME, "minecraft:stone_hoe", 1,
                    new InventoryCustody.ContainerSlot(stock.stores().getFirst().id(), i + 1), new ItemCondition(131, 130));
            items.add(ExactEquipmentState.fresh(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.EXACT_CUSTODY, item.id()),
                    item, Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION))));
        }
        if (reversed) Collections.reverse(items);
        var needs = List.of(new EquipmentDemand("field", List.of(new ToolRequirement(ToolAbilities.TILL, 0, 1)), places, wear, 100));
        var input = new OwnedProductionDemand.Input(rules, HOME, stock.stock(), stock.stores(), needs, items, household,
                List.of(forge, oven), workers, Map.of(FoodCatalog.BREAD, 100L), List.of(), 0, new SupplyPlanningWindow(96000));
        var result = OwnedProductionDemand.calculateDomestic(input, SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
        var repair = result.requests().stream().flatMap(request -> request.maintenance().stream()).toList();
        assertEquals(expectedRepairs, repair.size(), () -> diagnostic(result));
        assertEquals(expectedRepairs, repair.stream().map(ExactItemStack::id).distinct().count());
        assertEquals(24, result.requests().stream().filter(request -> request.recipe().product().itemKind().equals(FoodCatalog.BREAD))
                .mapToLong(OwnedProductionDemand.Request::batches).sum());
        var repairs = result.workplaces().stream().filter(value -> value.maintenanceTarget().isPresent()).toList();
        assertEquals(expectedRepairs, repairs.size());
        assertEquals(expectedRepairs, repairs.stream().mapToLong(value -> value.materials().getOrDefault("minecraft:cobblestone", 0L)).sum());
        if (expectedRepairs >= 2) {
            var expectedTargets = java.util.stream.IntStream.range(0, reserve)
                    .mapToObj(index -> "item:reserve-" + index).sorted().limit(expectedRepairs)
                    .map(SubjectId::new).collect(java.util.stream.Collectors.toSet());
            assertEquals(expectedTargets, repair.stream().map(ExactItemStack::id).collect(java.util.stream.Collectors.toSet()));
            // Each serial repair restores 65 useful operations and one distinct
            // concurrently available field position.
            assertFalse(result.requests().stream().anyMatch(request -> request.maintenance().isEmpty()
                    && request.recipe().product().itemKind().equals("minecraft:stone_hoe")));
        }
    }

    /** Worn tools that are never mended stay in the store for good and in the end leave no room for anything. */
    @ParameterizedTest @CsvSource({"false,0", "true,2"})
    void spentToolsAreMendedBeforeNewOnesAreMade(boolean renewing, int expectedRepairs) {
        var base = FrontierRulesets.installed("frontier-v3-natural-twelve-r43");
        var rules = renewing ? FrontierRulesets.withRenewedTools(base, "renewing-tools") : base;
        var workers = BOOTSTRAP.settlements().getFirst().residents().stream().limit(24)
                .map(value -> HumanPopulation.initialProfile(BOOTSTRAP, value, 0)).toList();
        var household = SettlementActivityState.fresh(HOUSE, workers.stream().map(ResidentProfile::id).toList(), rules.residentLife());
        var forge = station("renewing_forge", ProductionEquipment.FORGE, ProductionStationSpec.Capability.FABRICATION);
        var stock = batchStock(Map.of("minecraft:cobblestone", 16, "minecraft:stick", 16, "minecraft:oak_planks", 40));
        var items = new ArrayList<ExactEquipmentState>();
        for (int index = 0; index < 2; index++) {
            var item = new ExactItemStack(new SubjectId("item:spent-" + index), HOME, "minecraft:stone_hoe", 1,
                    new InventoryCustody.ContainerSlot(stock.stores().getFirst().id(), index + 1), new ItemCondition(131, 130));
            items.add(ExactEquipmentState.fresh(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.EXACT_CUSTODY, item.id()),
                    item, Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION))));
        }
        var needs = List.of(new EquipmentDemand("field", List.of(new ToolRequirement(ToolAbilities.TILL, 0, 1)), 2, 200, 100));
        var input = new OwnedProductionDemand.Input(rules, HOME, stock.stock(), stock.stores(), needs, items, household,
                List.of(forge), workers, Map.of(), List.of(), 0, new SupplyPlanningWindow(96000));
        var result = OwnedProductionDemand.calculateDomestic(input, SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
        var tools = result.requests().stream().filter(request -> rules.tools().find(request.recipe().product().itemKind()).isPresent()).toList();
        assertEquals(expectedRepairs, tools.stream().filter(request -> request.maintenance().isPresent()).count(), () -> diagnostic(result));
        assertEquals(renewing, tools.stream().allMatch(request -> request.maintenance().isPresent()), () -> diagnostic(result));
    }

    @Test void threeRepairsAndOneNewToolCanMeetTheSmallJointDemandWithoutSacrificingFood() {
        var rules = FrontierRulesets.installed("frontier-v3-natural-twelve-r43");
        var workers = BOOTSTRAP.settlements().getFirst().residents().stream().limit(24)
                .map(value -> HumanPopulation.initialProfile(BOOTSTRAP, value, 0)).toList();
        var household = SettlementActivityState.fresh(HOUSE, workers.stream().map(ResidentProfile::id).toList(), rules.residentLife());
        var stock = batchStock(Map.of("minecraft:cobblestone", 4, "minecraft:stick", 2, "minecraft:wheat", 60,
                "minecraft:coal", 1, "minecraft:oak_planks", 40));
        var items = new ArrayList<ExactEquipmentState>();
        for (int index = 0; index < 3; index++) {
            var item = new ExactItemStack(new SubjectId("item:small-repair-" + index), HOME, "minecraft:stone_hoe", 1,
                    new InventoryCustody.ContainerSlot(stock.stores().getFirst().id(), index), new ItemCondition(131, 130));
            items.add(ExactEquipmentState.fresh(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.EXACT_CUSTODY, item.id()),
                    item, Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION))));
        }
        var needs = List.of(new EquipmentDemand("field", List.of(new ToolRequirement(ToolAbilities.TILL, 0, 1)), 4, 600, 100));
        var forge = station("small_repair_forge", ProductionEquipment.FORGE, ProductionStationSpec.Capability.FABRICATION);
        var oven = station("small_repair_oven", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var input = new OwnedProductionDemand.Input(rules, HOME, stock.stock(), stock.stores(), needs, items, household,
                List.of(forge, oven), workers, Map.of(FoodCatalog.BREAD, 2L), List.of(), 0, new SupplyPlanningWindow(96000));
        var frame = OwnedProductionDemand.prepareComparison(input, SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
        var values = HouseholdServiceValuation.read(rules, frame.definition().orElseThrow().processes(), frame.coverage().orElseThrow()).unitValues();
        var advice = frame.portfolio().orElseThrow();
        var choice = ProductionPortfolioChoice.optimize(advice.alternative(0), values).alternatives().getFirst();
        var selected = advice.project(choice.allocation());
        assertEquals(4, choice.capabilityService(), () -> diagnostic(selected));
        assertEquals(3, selected.requests().stream().flatMap(request -> request.maintenance().stream()).map(ExactItemStack::id).distinct().count());
        assertEquals(1, selected.requests().stream().filter(request -> request.maintenance().isEmpty()
                && request.recipe().product().itemKind().equals("minecraft:wooden_hoe")).mapToLong(OwnedProductionDemand.Request::batches).sum());
        assertEquals(2, selected.requests().stream().filter(request -> request.recipe().product().itemKind().equals(FoodCatalog.BREAD))
                .mapToLong(OwnedProductionDemand.Request::batches).sum());
    }

    /** A forge can carry out one repair of an exact item. Once ordered there, the same
     * work is the order itself, never a second offer that would withdraw it. */
    @ParameterizedTest @CsvSource({"1,0,1", "2,0,1", "2,1,1", "4,0,1", "4,3,1", "4,0,2", "4,1,2", "4,2,2", "4,3,2", "4,0,3", "4,3,3", "4,0,8", "4,3,8", "8,0,3", "8,4,3", "8,7,3"})
    void scarceMaterialContinuesTheOrderedRepairBeforeStartingAnIdenticalOne(int worn, int ordered, int planks) {
        var rules = FrontierRulesets.installed("frontier-v3-natural-twelve-r43");
        var f = batchStock(Map.of("minecraft:spruce_planks", planks));
        var forge = station("ordered_repair", ProductionEquipment.FORGE, ProductionStationSpec.Capability.FABRICATION);
        var recipe = rules.production().recipes().stream().filter(value -> value.outcome() instanceof ProductionRecipeOutcome.Repair
                && value.product().itemKind().equals("minecraft:wooden_hoe")).findFirst().orElseThrow();
        var gear = java.util.stream.IntStream.range(0, worn).mapToObj(index -> {
            var item = new ExactItemStack(new SubjectId("item:worn-" + index), HOME, "minecraft:wooden_hoe", 1,
                    new InventoryCustody.ContainerSlot(f.stores().getFirst().id(), 18 + index), new ItemCondition(59, 58));
            return ExactEquipmentState.fresh(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.EXACT_CUSTODY, item.id()), item,
                    Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION)));
        }).toList();
        var target = gear.get(ordered).item();
        var order = new StationSupplyOrder(forge.owner(), 1, recipe.id(), 1, Map.of("minecraft:spruce_planks", 1), Optional.of(target), target.id());
        forge = forge.prepared(order).apply(forge);
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), rules.residentLife());
        var needs = List.of(new EquipmentDemand("field", List.of(new ToolRequirement(ToolAbilities.TILL, 0, 1)), worn, 20L * worn, 100));
        var input = new OwnedProductionDemand.Input(rules, HOME, f.stock(), f.stores(), needs, gear, household,
                List.of(forge), List.of(worker), Map.of(), List.of(), 0, new SupplyPlanningWindow(24000));
        var selected = OwnedProductionDemand.calculateDomestic(input, SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
        assertTrue(selected.requests().stream().noneMatch(value -> value.maintenance().filter(target::equals).isPresent()),
                () -> "the ordered repair was offered as new work: " + diagnostic(selected));
        assertTrue(selected.definition().orElseThrow().completions().stream().anyMatch(value -> value.preparation().filter(order::equals).isPresent()),
                () -> "the feasible order was not continued: " + diagnostic(selected));
    }

    /** The order takes one place in a joint crew. Its own target offered again as new work must not. */
    @ParameterizedTest @CsvSource({"0,2", "9,2", "0,4", "9,4", "46,4"})
    void anOrderedRepairTakesPartInAJointCrew(int ordered, int cobble) {
        var rules = FrontierRulesets.installed("frontier-v3-natural-twelve-r43");
        var workers = BOOTSTRAP.settlements().getFirst().residents().stream().limit(24)
                .map(value -> HumanPopulation.initialProfile(BOOTSTRAP, value, 0)).toList();
        var household = SettlementActivityState.fresh(HOUSE, workers.stream().map(ResidentProfile::id).toList(), rules.residentLife());
        var forge = station("crew_forge", ProductionEquipment.FORGE, ProductionStationSpec.Capability.FABRICATION);
        var oven = station("crew_oven", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var stock = batchStock(Map.of("minecraft:cobblestone", cobble, "minecraft:stick", 2, "minecraft:wheat", 76,
                "minecraft:coal", 1, "minecraft:oak_planks", 40));
        var items = java.util.stream.IntStream.range(0, 47).mapToObj(index -> wornStoneHoe("item:reserve-" + index, stock.stores().getFirst().id(), index + 1)).toList();
        var target = items.get(ordered).item();
        forge = repairing(rules, forge, target);
        var needs = List.of(new EquipmentDemand("field", List.of(new ToolRequirement(ToolAbilities.TILL, 0, 1)), 10, 600, 100));
        var input = new OwnedProductionDemand.Input(rules, HOME, stock.stock(), stock.stores(), needs, items, household,
                List.of(forge, oven), workers, Map.of(FoodCatalog.BREAD, 100L), List.of(), 0, new SupplyPlanningWindow(96000));
        var result = OwnedProductionDemand.calculateDomestic(input, SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
        assertTrue(continues(result, target), () -> "the order was replaced: " + diagnostic(result));
        var others = result.requests().stream().flatMap(request -> request.maintenance().stream()).map(ExactItemStack::id).toList();
        assertFalse(others.contains(target.id()), () -> "the ordered repair was offered again: " + diagnostic(result));
        assertEquals(cobble - 1, others.stream().distinct().count(), () -> diagnostic(result));
    }

    @Test void anOrderedRepairIsDueWhenItsToolIsNeededLikeANewOne() {
        long horizon = 96000, target = 8000;
        var rules = FrontierRulesets.installed("frontier-v3-natural-twelve-r43");
        var workers = BOOTSTRAP.settlements().getFirst().residents().stream().limit(6)
                .map(value -> HumanPopulation.initialProfile(BOOTSTRAP, value, 0)).toList();
        var household = SettlementActivityState.fresh(HOUSE, workers.stream().map(ResidentProfile::id).toList(), rules.residentLife());
        var stock = batchStock(Map.of("minecraft:wheat", 12, "minecraft:oak_planks", 12, "minecraft:cobblestone", 1));
        var ordered = wornStoneHoe("item:ordered-hoe", stock.stores().getFirst().id(), 6);
        var spare = wornStoneHoe("item:spare-hoe", stock.stores().getFirst().id(), 7);
        var forge = repairing(rules, station("due_forge", ProductionEquipment.FORGE, ProductionStationSpec.Capability.FABRICATION), ordered.item());
        var oven = station("due_oven", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var demand = new EquipmentDemand("field", List.of(new ToolRequirement(ToolAbilities.TILL, 0, 1)), 1, 2, 150)
                .supporting(Set.of("minecraft:wheat"), ActorActivityKind.FIELD_HARVEST);
        var work = Map.of(workers.getLast().id().value(), 48000L);
        long wave = target + rules.goodsTrade().supplyPlanning().commodities().get("minecraft:stone_hoe").leadTicks();
        var wear = List.of(new FiniteProductionCapacity.Limit(1, 2));
        var field = new CultivationProductionWitness(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.CULTIVATION, HOME),
                ResourceSiteKind.WHEAT_FIELD, 0, 0, 0, Map.of(new SubjectId("site:field"), 1L), 1000, work,
                List.of(new SupplyPlanner.OutputRelease(wave, 1)), List.of(new FiniteProductionCapacity.Limit(1, 120)),
                new FiniteProductionCapacity(Map.of(ordered.item().id().value(), 2L), wear), wear, List.of());
        var crop = new SupplyPlanner.Process(field.process(), field.item(), 1, Map.of(), 0, Map.of(), 0,
                wave, wave, 1, 120, work, 1, field.releases(), Optional.of(field.tools()), field.labourLimits());
        var input = new OwnedProductionDemand.Input(rules, HOME, stock.stock(), stock.stores(), List.of(demand), List.of(ordered, spare), household,
                List.of(forge, oven), workers, Map.of(FoodCatalog.BREAD, 3L), List.of(crop), 0, new SupplyPlanningWindow(horizon))
                .withSourceWitnesses(Map.of(crop.id(), field));
        var result = OwnedProductionDemand.calculateDomestic(input, SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
        var alternative = result.portfolio().orElseThrow().alternative(0);
        for (var item : List.of(ordered.item(), spare.item()))
            assertEquals(List.of(target), ProductionPlanningEvidence.requests(alternative).stream().filter(root -> root.item().contains(item.id().value()))
                    .map(ProductionChainAllocation.Request::deadline).toList(), () -> item.id() + " " + diagnostic(result));
        assertTrue(alternative.serviceDemands().stream().flatMap(value -> value.recovery().stream())
                .anyMatch(value -> value.targets().keySet().stream().anyMatch(key -> key.contains(ordered.item().id().value()))),
                "only the replacement of the ordered repair was compared");
    }

    private static ExactEquipmentState wornStoneHoe(String id, SubjectId store, int slot) { return wornStoneHoe(id, store, slot, 130); }
    private static ExactEquipmentState wornStoneHoe(String id, SubjectId store, int slot, int damage) {
        var item = new ExactItemStack(new SubjectId(id), HOME, "minecraft:stone_hoe", 1,
                new InventoryCustody.ContainerSlot(store, slot), new ItemCondition(131, damage));
        return ExactEquipmentState.fresh(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.EXACT_CUSTODY, item.id()),
                item, Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION)));
    }

    private static ProductionStationOwnerState repairing(FrontierRuleset rules, ProductionStationOwnerState forge, ExactItemStack target) {
        var recipe = rules.production().recipes().stream().filter(value -> value.outcome() instanceof ProductionRecipeOutcome.Repair
                && value.product().itemKind().equals(target.itemKind())).findFirst().orElseThrow();
        return forge.prepared(new StationSupplyOrder(forge.owner(), 1, recipe.id(), 1, Map.of("minecraft:cobblestone", 1),
                Optional.of(target), target.id())).apply(forge);
    }

    private static boolean continues(OwnedProductionDemand.Result result, ExactItemStack target) {
        return result.definition().orElseThrow().completions().stream()
                .anyMatch(value -> value.preparation().flatMap(StationSupplyOrder::maintenance).filter(target::equals).isPresent());
    }

    @Test void anUnfundedPreparedRepairDoesNotHideAnotherStationsFeasibleRepairOfTheSameFreeTarget() {
        var rules = FrontierRulesets.installed("frontier-v3-natural-twelve-r43");
        var f = batchStock(Map.of("minecraft:cobblestone", 1));
        var first = station("unfunded_repair", ProductionEquipment.FORGE, ProductionStationSpec.Capability.FABRICATION);
        var second = station("funded_repair", ProductionEquipment.FORGE, ProductionStationSpec.Capability.FABRICATION);
        var custody = second.station().custody(ActorContainerItemOrder.StationPort.INPUT);
        var source = f.stock().resources().accounts().values().iterator().next();
        var stock = OwnedStockFixtures.fresh(STOCK, f.stock().resources().transferToNewAccount(source.id(),
                new CustodyAccount(ContainerResourceAccounts.id(custody), custody, source.lotQuantities(), Map.of())), f.stock().controllers());
        var target = new ExactItemStack(new SubjectId("item:movable-repair"), HOME, "minecraft:stone_hoe", 1,
                new InventoryCustody.ContainerSlot(f.stores().getFirst().id(), 20), new ItemCondition(131, 130));
        var gear = ExactEquipmentState.fresh(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.EXACT_CUSTODY, target.id()),
                target, Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION)));
        var recipe = rules.production().recipes().stream().filter(value -> value.outcome() instanceof ProductionRecipeOutcome.Repair
                && value.product().itemKind().equals(target.itemKind())).findFirst().orElseThrow();
        var order = new StationSupplyOrder(first.owner(), 1, recipe.id(), 1, Map.of("minecraft:cobblestone", 1), Optional.of(target), target.id());
        first = first.prepared(order).apply(first);
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), rules.residentLife());
        var needs = List.of(new EquipmentDemand("field", List.of(new ToolRequirement(ToolAbilities.TILL, 0, 1)), 1, 20, 100));
        var input = new OwnedProductionDemand.Input(rules, HOME, stock, f.stores(), needs, List.of(gear), household,
                List.of(first, second), List.of(worker), Map.of(), List.of(), 0, new SupplyPlanningWindow(24000));
        var selected = OwnedProductionDemand.calculateDomestic(input, SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
        assertTrue(selected.workplaces().stream().anyMatch(value -> value.station().equals(second.station().id())
                && value.maintenanceTarget().filter(target.id()::equals).isPresent()), () -> diagnostic(selected));
        assertTrue(selected.definition().orElseThrow().completions().stream().noneMatch(value -> value.preparation().filter(order::equals).isPresent()));
        assertEquals(1, selected.requests().stream().filter(value -> value.maintenance().isPresent()).count(), "both providers compete for one exact target");
    }

    @ParameterizedTest @CsvSource({"false,50", "true,50", "false,100", "true,100"})
    void aBoundToolManufactureOrRepairUsesOnlyRemainingWorkAndNoSecondMaterialPurchase(boolean repair, int completedPercent) {
        var rules = FrontierRulesets.installed("frontier-v3-natural-twelve-r43");
        String kind = "minecraft:wooden_hoe";
        var recipe = rules.production().recipes().stream().filter(value -> value.product().itemKind().equals(kind)
                && (repair ? value.outcome() instanceof ProductionRecipeOutcome.Repair : value.outcome() instanceof ProductionRecipeOutcome.Individual))
                .findFirst().orElseThrow();
        var materials = ProductionRecipeInputs.select(recipe, item -> 1L);
        var f = batchStock(materials);
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), rules.residentLife());
        var forge = station("bound_tool_completion", ProductionEquipment.FORGE, ProductionStationSpec.Capability.FABRICATION);
        var custody = forge.station().custody(ActorContainerItemOrder.StationPort.INPUT);
        var account = ContainerResourceAccounts.id(custody);
        var source = f.stock().resources().accounts().values().iterator().next();
        var stock = OwnedStockFixtures.fresh(STOCK, f.stock().resources().transferToNewAccount(source.id(),
                new CustodyAccount(account, custody, source.lotQuantities(), Map.of())), f.stock().controllers());
        var bound = new ProductionOperation.FungibleInput(account, stock.resources().accounts().get(account).lotQuantities(), Map.of());
        var target = new ExactItemStack(new SubjectId("item:bound-hoe"), HOME, kind, 1,
                new InventoryCustody.ContainerSlot(forge.station().containerId(), forge.station().maintenanceSlot().orElseThrow()), new ItemCondition(59, 58));
        var gear = ExactEquipmentState.fresh(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.EXACT_CUSTODY, target.id()), target, Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION)));
        long full = Math.multiplyExact(rules.workCatalog().require(kind, WorkOperation.PRODUCE).workUnits(), 1000L);
        long completed = full * completedPercent / 100;
        var operation = new ProductionOperation(new ProductionOperation.Id(new SubjectId("operation:bound-tool")), forge.station().id(),
                new SubjectId("work:bound-tool"), recipe.id(), repair ? new ProductionOperation.RepairInput(bound, target) : bound,
                repair ? target.id() : new SubjectId("item:new-hoe"), materials.values().stream().mapToInt(Integer::intValue).sum(), 1,
                Optional.of(new WorkProgress(full, completed, 0, 0, 0)), false, new ProductionOperation.SettlementInitiator(HOME), Optional.empty());
        forge = new ProductionStationOwnerState(forge.owner(), HOME, forge.station(), 1, forge.machine().start(operation), Optional.empty(), Optional.empty(), 0);
        var needs = List.of(new EquipmentDemand("field", List.of(new ToolRequirement(ToolAbilities.TILL, 0, 1)), 1, 20, 100));
        var input = new OwnedProductionDemand.Input(rules, HOME, stock, f.stores(), needs, repair ? List.of(gear) : List.of(), household,
                List.of(forge), List.of(worker), Map.of(), List.of(), 0, new SupplyPlanningWindow(24000));
        var selected = OwnedProductionDemand.calculateDomestic(input, SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
        assertTrue(selected.definition().orElseThrow().completions().stream().anyMatch(value -> value.operation().filter(operation.id()::equals).isPresent()),
                () -> diagnostic(selected));
        assertTrue(selected.requests().isEmpty(), "a bound continuation is not another manufacture or repair request");
        if (repair) {
            String product = "service:repair:" + target.id().value() + "/" + target.condition() + "/" + recipe.id().value();
            var remainder = new ProductionRemainder(new CanonicalOwnerId(STOCK.world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME),
                    "retained-repair", 0, Map.of(), Map.of(new ProductionRemainder.Station(forge.station().id(), recipe.id().value(), Optional.of(target.id()), product), 1L));
            var compatible = new OwnedProductionDemand.Input(rules, HOME, stock, f.stores(), needs, List.of(gear), household,
                    List.of(forge), List.of(worker), Map.of(), List.of(), 0, input.window(), Map.of(), ProductionCommitments.NONE.preserving(remainder));
            var frame = OwnedProductionDemand.prepareComparison(compatible, SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
            var advice = frame.portfolio().orElseThrow();
            var choice = ProductionPortfolioChoice.optimize(advice.alternative(0), Map.of(product, 100L));
            assertTrue(choice.commonWitness(), "moving the same exact repair into its bound completion must preserve its producer minimum");
            var retained = advice.project(choice.alternatives().getFirst().allocation());
            assertTrue(retained.definition().orElseThrow().completions().stream().anyMatch(value -> value.operation().filter(operation.id()::equals).isPresent()));
            assertTrue(retained.requests().isEmpty(), "an already bound repair is continued, not ordered a second time");
            String otherCondition = "service:repair:" + target.id().value() + "/" + new ItemCondition(59, 57) + "/" + recipe.id().value();
            var changed = new ProductionRemainder(remainder.owner(), remainder.programme(), 0, Map.of(), Map.of(
                    new ProductionRemainder.Station(forge.station().id(), recipe.id().value(), Optional.of(target.id()), otherCondition), 1L));
            var incompatible = new OwnedProductionDemand.Input(rules, HOME, stock, f.stores(), needs, List.of(gear), household,
                    List.of(forge), List.of(worker), Map.of(), List.of(), 0, input.window(), Map.of(), ProductionCommitments.NONE.preserving(changed));
            assertThrows(ProductionPlanningIncomplete.class,
                    () -> OwnedProductionDemand.prepareComparison(incompatible, SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY),
                    "a later repair of the same item at another wear state is a different obligation");
        }
        assertTrue(selected.supply().preferredPurchaseQuantities().isEmpty());
        int speed = StationSupplyPlanning.provisioningSpeed(rules, recipe, List.of(worker));
        assertEquals(Math.ceilDiv(full - completed, speed), selected.coverage().orElseThrow().expenditure().orElseThrow().productiveTicks(),
                "paid work needs no second labour assignment while its physical transformation is still pending");
        assertTrue(ProductionEquipmentCoverage.read(rules, HOME, repair ? List.of(gear) : List.of(), List.of(forge), stock, List.of()).projected().isEmpty(),
                "an unselected bound operation is not available equipment");
        assertEquals(1, ProductionEquipmentCoverage.read(rules, HOME, repair ? List.of(gear) : List.of(), List.of(forge), stock,
                selected.definition().orElseThrow().completions()).projected().size());
    }

    @Test void aRunningBatchUsesOnlyRemainingWorkAndNeverRebuysItsBoundGrain() {
        var f = batchStock(Map.of("minecraft:wheat", 3, "minecraft:coal", 8));
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var oven = station("paid_progress", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var recipe = RULES.production().require(BakeryRecipes.BREAD);
        var lot = f.stock().resources().lots().values().stream().filter(value -> value.itemKind().equals("minecraft:wheat")).findFirst().orElseThrow().id();
        var source = f.stock().resources().accounts().values().stream().filter(value -> value.lotQuantities().containsKey(lot)).findFirst().orElseThrow();
        var custody = oven.station().custody(ActorContainerItemOrder.StationPort.INPUT); var account = ContainerResourceAccounts.id(custody);
        var ledger = f.stock().resources().transferToNewAccount(source.id(), new CustodyAccount(account, custody, Map.of(lot, 3), Map.of()));
        var stock = OwnedStockFixtures.fresh(STOCK, ledger, f.stock().controllers());
        long full = Math.multiplyExact(RULES.workCatalog().require(FoodCatalog.BREAD, WorkOperation.PRODUCE).workUnits(), 1000L);
        var operation = new ProductionOperation(new ProductionOperation.Id(new SubjectId("operation:paid-progress")), oven.station().id(),
                new SubjectId("work:paid-progress"), recipe.id(), new ProductionOperation.FungibleInput(account, Map.of(lot, 3), Map.of()),
                new SubjectId("lot:paid-progress"), 3, 1, Optional.of(new WorkProgress(full, full / 2, 0, 0, 0)), false,
                new ProductionOperation.SettlementInitiator(HOME), Optional.empty());
        oven = new ProductionStationOwnerState(oven.owner(), HOME, oven.station(), 1, oven.machine().start(operation), Optional.empty(), Optional.empty(), 0);
        var input = new OwnedProductionDemand.Input(RULES, HOME, stock, f.stores(), List.of(), List.of(), household,
                List.of(oven), List.of(worker), Map.of(FoodCatalog.BREAD, 1L), List.of(), 0, new SupplyPlanningWindow(24000));
        var selected = OwnedProductionDemand.calculateDomestic(input, SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
        assertEquals(1, selected.coverage().orElseThrow().quantities().get(FoodCatalog.BREAD));
        assertTrue(selected.definition().orElseThrow().completions().stream().anyMatch(value -> value.operation().filter(operation.id()::equals).isPresent()));
        assertTrue(selected.requests().stream().noneMatch(value -> value.recipe().id().equals(recipe.id())), "completion is not a second manufacture request");
        int speed = StationSupplyPlanning.provisioningSpeed(RULES, recipe, List.of(worker));
        assertEquals(Math.ceilDiv(full - full / 2, speed), selected.coverage().orElseThrow().expenditure().orElseThrow().productiveTicks());
        assertEquals(3, stock.resources().totalQuantity(HOME, "minecraft:wheat"));
    }

    @Test void missingHoesForMatureWheatAreCapacityRestorationForTheFoodChain() {
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var permissions = new ResidentWorkPermissions(Map.of(ResidentWorkKind.AGRICULTURE, Set.of(worker.id())));
        var site = new SubjectId("site:wheat");
        var cell = new ResourceFieldLayout.CellId(1);
        var layout = new ResourceFieldLayout(1, 2,
                List.of(new ResourceFieldLayout.Cell(cell, FLOOR.support().offset(0, 1, 0), FLOOR, FLOOR)), List.of());
        var mature = new ResourceFieldCycle.CellState(ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.Crop.MATURE,
                ResourceSiteLifecycle.MATURE_STAGE, false, false);
        var declaration = new ResourceSiteDeclaration(site, HOME, new SubjectId("structure:farm"),
                ResourceSiteKind.WHEAT_FIELD, new FieldLandOrigin(FieldLandOrigin.Kind.SURVEYED, Map.of(cell, ResourceFieldCycle.Soil.DIRT)));
        var bareCell = new ResourceFieldCycle.CellState(ResourceFieldCycle.Soil.DIRT, ResourceFieldCycle.Crop.ABSENT, 0, false, false);
        var bare = new ResourceSiteState(Map.of(), Map.of(), Map.of())
                .declare(declaration, ResourceFieldCycle.restore(site, layout, 1, Map.of(cell, bareCell)));
        var fields = bare.replace(bare.site(site), ResourceFieldCycle.restore(site, layout, 1, Map.of(cell, mature)));
        var grant = new SiteUseState.Grant(new SubjectId("land:wheat"), SiteUseState.Kind.CULTIVATION, HOME, 1);
        var state = new CultivationOwnerState(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.CULTIVATION, HOME),
                1, 1, fields, Map.of(new SiteUseState.Operation(SiteUseState.Kind.CULTIVATION, site), Set.of(grant)),
                Optional.empty(), 0, 0, Map.of(), Map.of(), 0, Map.of(), Map.of());

        var equipment = CultivationWorkload.assess(BOOTSTRAP, SettlementDailySchedule.from(RULES.residentLife()), state.fields(), HOME, List.of(worker),
                Map.of(ResourceSiteKind.WHEAT_FIELD, 3L), permissions, Map.of(ResourceSiteKind.WHEAT_FIELD, List.of(FLOOR.support())), Map.of()).equipmentNeeds();
        var stores = Map.of(ResourceSiteKind.WHEAT_FIELD, List.of(FLOOR.support()));
        var window = new SupplyPlanningWindow(RULES.residentLife().dayTicks() * 4L);
        var surveyed = FrontierBootstrapper.create(BOOTSTRAP.worldId(), 140, FrontierRulesets.installed("frontier-v3-clinical-care-r35"));
        var first = FieldSupplyCapacity.quote(surveyed, HOME, fields, List.of(worker), List.of(),
                stores, Map.of(), window, Map.of(), OptionalLong.of(0));
        assertTrue(first.processes().isEmpty());
        assertFalse(first.expansions().isEmpty());
        assertTrue(CultivationProductionRequests.witnesses(state, batchStock(Map.of("minecraft:coal", 1)).stock(), first, 0).isEmpty());
        var position = layout.cells().getFirst().crop();
        var occupied = FieldSupplyCapacity.quote(surveyed, HOME, fields, List.of(worker), List.of(),
                stores, Map.of(), window, Map.of(), OptionalLong.of(0), Set.of(position));
        assertTrue(occupied.expansions().isEmpty());

        var held = batchStock(Map.of("minecraft:cobblestone", 2, "minecraft:stick", 2,
                "minecraft:wheat", 2, "minecraft:coal", 1));
        var home = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var stations = List.of(station("work", ProductionEquipment.WOODWORKING, ProductionStationSpec.Capability.WOODWORKING),
                station("bread", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING),
                station("forge", ProductionEquipment.FORGE, ProductionStationSpec.Capability.FABRICATION));
        var input = new OwnedProductionDemand.Input(RULES, HOME, held.stock(), held.stores(), equipment, List.of(), home,
                stations, List.of(worker), Map.of(FoodCatalog.BREAD, 1L), first.processes(), 0, window)
                .withExpansions(first.expansions());
        var advice = OwnedProductionDemand.prepareComparison(input, SourcingMarket.none(), Map.of(),
                OwnedProductionDemand.TimedSupply.EMPTY).portfolio().orElseThrow();
        var best = ProductionPortfolioChoice.optimize(advice.alternative(0),
                Map.of(FoodCatalog.BREAD, 1000000L, "minecraft:stone_hoe", 1000L)).alternatives().getFirst().allocation();
        assertEquals(1L, best.quantities().get(FoodCatalog.BREAD), () -> best.next().releases().toString());
        var projected = advice.project(best);
        assertEquals(List.of("minecraft:stone_hoe"), projected.requests().stream()
                .map(request -> request.recipe().product().itemKind()).toList());
        assertTrue(projected.sourceCapacity().isEmpty());
        assertTrue(projected.definition().orElseThrow().sourceRequests().isEmpty());
        var production = demand(Map.of("minecraft:oak_planks", 2, "minecraft:stick", 2),
                new ResourceCustody.Container(STORE), equipment.getFirst(), false);
        assertEquals(Set.of("minecraft:wheat", FoodCatalog.BREAD), production.capacityRestoration().get("minecraft:wooden_hoe"));
        assertTrue(production.requests().stream().anyMatch(request -> request.recipe().product().itemKind().equals("minecraft:wooden_hoe")
                && request.inputsReady()));
        assertTrue(CultivationWorkload.assess(BOOTSTRAP, SettlementDailySchedule.from(RULES.residentLife()), state.fields(), HOME, List.of(worker),
                Map.of(), permissions, Map.of(ResourceSiteKind.WHEAT_FIELD, List.of(FLOOR.support())), Map.of()).equipmentNeeds().isEmpty());
    }

    @ParameterizedTest @ValueSource(strings = {"hoe", "axe", "pickaxe", "shovel"})
    void wornWoodenToolsCanBeRepairedBeforeTheLastWorkingToolIsSpent(String shape) {
        var rules = FrontierRulesets.installed("frontier-v3-natural-twelve-r43");
        var materials = batchStock(Map.of("minecraft:spruce_planks", 1));
        String kind = "minecraft:wooden_" + shape;
        String ability = switch (shape) {
            case "hoe" -> ToolAbilities.TILL; case "axe" -> ToolAbilities.CHOP;
            case "pickaxe" -> ToolAbilities.MINE; case "shovel" -> ToolAbilities.DIG;
            default -> throw new AssertionError(shape);
        };
        var definition = rules.tools().require(kind);
        var worn = new ExactItemStack(new SubjectId("item:worn-wood"), HOME, kind, 1,
                new InventoryCustody.ContainerSlot(materials.stores().getFirst().id(), 20),
                new ItemCondition(definition.durability(), definition.durability() - 1));
        var healthy = new ExactItemStack(new SubjectId("item:working-wood"), HOME, kind, 1,
                new InventoryCustody.ContainerSlot(materials.stores().getFirst().id(), 21),
                new ItemCondition(definition.durability(), definition.durability() - 2));
        var equipment = List.of(worn, healthy).stream().map(item -> ExactEquipmentState.fresh(
                new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.EXACT_CUSTODY, item.id()), item,
                Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION)))).toList();
        var need = new EquipmentDemand("renewable-work", List.of(new ToolRequirement(ability, 0, 1)), 1, 80, 200);
        var deficit = EquipmentStockProjection.deficits(rules.tools(), List.of(
                new EquipmentStockProjection.Unit(worn.id(), kind, worn.condition()),
                new EquipmentStockProjection.Unit(healthy.id(), kind, healthy.condition())), List.of(need)).getFirst();
        assertEquals(0, deficit.missingUnits(), "the working tool can still perform a whole operation");
        assertTrue(deficit.missingWear() > 0, "the next work already requires replenishment");
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), rules.residentLife());
        var forge = station("wooden_maintenance", ProductionEquipment.FORGE, ProductionStationSpec.Capability.FABRICATION);
        var input = new OwnedProductionDemand.Input(rules, HOME, materials.stock(), materials.stores(), List.of(need), equipment,
                household, List.of(forge), List.of(worker), Map.of(), List.of(), 0, new SupplyPlanningWindow(24000));
        var unspent = List.of(worn, healthy.withCondition(definition.pristine())).stream().map(item -> ExactEquipmentState.fresh(
                new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.EXACT_CUSTODY, item.id()), item,
                Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION)))).toList();
        var beforeWear = OwnedProductionDemand.calculate(new OwnedProductionDemand.Input(rules, HOME, materials.stock(), materials.stores(), List.of(need),
                unspent, household, List.of(forge), List.of(worker), Map.of(), List.of(), 0, new SupplyPlanningWindow(24000)));
        assertTrue(beforeWear.requests().isEmpty(), "a distant optional wear forecast does not require immediate repair of every spare");
        var selected = OwnedProductionDemand.calculate(input);
        var repair = selected.requests().stream().filter(request -> request.maintenance().isPresent()).findFirst().orElseThrow(() ->
                new AssertionError(diagnostic(selected) + "; services=" + selected.portfolio().map(value -> value.serviceDemands()).orElse(List.of())));
        assertEquals(Optional.of(worn), repair.maintenance(), () -> "the working tool must remain available; " + diagnostic(selected) + "; services=" + selected.portfolio().map(value -> value.serviceDemands()).orElse(List.of()));
        var plan = SettlementProductionPlanning.choose(rules, guardEconomy(0), materials.stock(), materials.stores(), equipment,
                List.of(worker), household, List.of(forge), List.of(), selected, 0);
        var order = plan.step(forge.owner()).flatMap(SettlementProductionPlan.Step::preparation).orElseThrow();
        assertEquals(Optional.of(worn), order.maintenance());
        assertEquals(Map.of("minecraft:spruce_planks", 1), order.materials(), "repair needs neither another tool nor handle sticks");
        assertFalse(repair.recipe().requiresCombustion());
        assertEquals(worn.id(), repair.maintenance().orElseThrow().id());
        assertEquals(definition.durability() - 1, worn.condition().damage(), "planning cannot restore the actual item");
    }

    @Test void aDispatchedExactRepairBlocksTheForgeOnlyUntilTheOwnerConfirmsDeparture() {
        var rules = FrontierRulesets.installed("frontier-v3-natural-twelve-r43");
        var input = batchStock(Map.of("minecraft:iron_ingot", 1));
        var person = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(person.id()), rules.residentLife());
        var forge = station("recovery_forge", ProductionEquipment.FORGE, ProductionStationSpec.Capability.FABRICATION);
        var spec = forge.station();
        var repairedItem = new SubjectId("item:previous-wooden-hoe");
        var old = new ExactItemStack(repairedItem, HOME, "minecraft:wooden_hoe", 1,
                new InventoryCustody.ContainerSlot(spec.containerId(), spec.maintenanceSlot().orElseThrow()), new ItemCondition(59, 58));
        var recipe = rules.production().require(new ProductionRecipe.Id("pale_mirror:repair_wooden_hoe"));
        long duration = rules.workCatalog().require(old.itemKind(), WorkOperation.PRODUCE).workUnits();
        var operation = new ProductionOperation(new ProductionOperation.Id(new SubjectId("production:first-repair")), spec.id(),
                new SubjectId("order:first-repair"), recipe.id(), new ProductionOperation.RepairInput(new ProductionOperation.FungibleInput(
                        ContainerResourceAccounts.id(spec.custody(ActorContainerItemOrder.StationPort.INPUT)),
                        Map.of(new SubjectId("lot:spent-plank"), 1), Map.of()), old), old.id(), 1, 1,
                Optional.of(WorkProgress.pending(duration, 0).resume(0, 1000, duration).pause(duration)), false,
                new ProductionOperation.SettlementInitiator(HOME), Optional.empty()).confirmTransformation();
        var prior = forge.machine();
        var held = new ProductionStationOwnerState.Changed(forge.revision(), new ProductionStations.Machine(spec.id(),
                prior.combustion(), Optional.of(operation), prior.revision() + 1, Optional.empty(), Optional.empty(),
                prior.outputAuthority(), Optional.empty()), Optional.empty(), Optional.empty(), Long.MAX_VALUE).apply(forge);
        var output = ProductionIndividualResult.resolve(recipe, rules.tools(), old.id(), HOME,
                new InventoryCustody.ContainerSlot(spec.containerId(), spec.outputSlot()), Optional.of(old));
        var first = ExactEquipmentState.fresh(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.EXACT_CUSTODY, old.id()),
                output, Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION)));
        var worn = new ExactItemStack(new SubjectId("item:next-iron-hoe"), HOME, "minecraft:iron_hoe", 1,
                new InventoryCustody.ContainerSlot(input.stores().getFirst().id(), 20), new ItemCondition(250, 249));
        var second = ExactEquipmentState.fresh(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.EXACT_CUSTODY, worn.id()),
                worn, first.permittedUses());
        var needs = List.of(new EquipmentDemand("field", List.of(new ToolRequirement(ToolAbilities.TILL, 2, 1)), 1, 30, 149));
        long tick = duration + 1;
        var installed = new ResourceStockGenesis.Source(new ContainerRecord(spec.containerId(), HOME, spec.inventorySize(),
                ContainerPurpose.PRODUCTION_STATION, Optional.of(spec)), new ContainerSurface(spec.containerId(),
                FLOOR.support().offset(0, 1, 0), ContainerSurfaceStatus.ACTIVE), new PhysicalCustodyLease(
                ReferenceContainerCustody.scopeId(spec.containerId()), spec.containerId(), ReferenceContainerCustody.PROVIDER_ID, 1, 0, 0,
                PhysicalCustodyLeaseStatus.ACQUIRED, null));
        var wait = ProductionStationReview.decide(held, input.stock(), Optional.empty(), installed, rules.production(),
                rules.workCatalog(), rules.tools(), tick, Optional.of(first));
        assertEquals(Set.of(ProductionStationReview.Reason.EXACT_OUTPUT_DEPARTURE), wait.gate().reasons());
        assertTrue(wait.gate().deadline().isEmpty());
        assertFalse(held.canPrepare());
        assertTrue(held.canPrepareNext(), "the finished tool only waits to be collected");
        assertFalse(StationSupplyPlanning.accepts(rules, held));
        var successor = new StationSupplyOrder(held.owner(), held.revision() + 1, recipe.id(), 1, Map.of("minecraft:oak_planks", 1),
                Optional.of(new ExactItemStack(new SubjectId("item:second-wooden-hoe"), HOME, "minecraft:wooden_hoe", 1,
                        new InventoryCustody.ContainerSlot(input.stores().getFirst().id(), 22), new ItemCondition(59, 58))),
                new SubjectId("item:second-wooden-hoe"));
        var staged = held.prepared(successor).apply(held);
        assertEquals(staged, io.farfrontier.palemirror.frontier.v3.persistence.ProductionStationOwnerCodec.snapshot(
                io.farfrontier.palemirror.frontier.v3.persistence.ProductionStationOwnerCodec.snapshot(staged)));
        assertFalse(staged.canPrepareNext(), "one order ahead at most");
        var kept = ProductionStationReview.decide(staged, input.stock(), Optional.empty(), installed, rules.production(),
                rules.workCatalog(), rules.tools(), tick, Optional.of(first));
        assertEquals(Set.of(ProductionStationReview.Reason.EXACT_OUTPUT_DEPARTURE), kept.gate().reasons());
        var stale = ProductionStationReview.decide(held, input.stock(), Optional.empty(), installed, rules.production(),
                rules.workCatalog(), rules.tools(), tick + 1, Optional.of(second));
        assertTrue(stale.change().isEmpty(), "a publication for another exact owner is not evidence that the retained item left");
        assertEquals(Set.of(ProductionStationReview.Reason.REPAIR_TARGET), stale.gate().reasons());

        var moved = ExactEquipmentState.fresh(first.owner(), output.withCustody(
                new InventoryCustody.ContainerSlot(input.stores().getFirst().id(), 21)), first.permittedUses());
        var freed = ProductionStationReview.decide(held, input.stock(), Optional.empty(), installed, rules.production(),
                rules.workCatalog(), rules.tools(), tick, Optional.of(moved)).change().orElseThrow().apply(held);
        assertTrue(freed.canPrepare());
        var released = ProductionStationReview.decide(staged, input.stock(), Optional.empty(), installed, rules.production(),
                rules.workCatalog(), rules.tools(), tick, Optional.of(moved)).change().orElseThrow().apply(staged);
        assertTrue(released.machine().operation().isEmpty());
        assertEquals(Optional.of(successor), released.supply(), "collecting the finished tool leaves the next order in place");
        assertTrue(ProductionExecutionProgramme.changed(held, freed));
        assertFalse(ProductionExecutionProgramme.changed(freed, freed));
        for (var state : List.of(held, freed)) {
            var tools = List.of(state == held ? first : moved, second);
            var facts = new OwnedProductionDemand.Input(rules, HOME, input.stock(), input.stores(), needs, tools, household,
                    List.of(state), List.of(person), Map.of(), List.of(), tick, new SupplyPlanningWindow(96000));
            var choice = OwnedProductionDemand.calculateDomestic(facts, SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
            var values = HouseholdServiceValuation.read(rules, choice.definition().orElseThrow().processes(), choice.coverage().orElseThrow());
            var query = ProductionPlanningEvidence.portfolioInput(choice.portfolio().orElseThrow().alternative(0), values.unitValues());
            var initial = ProductionPlanningEvidence.replay(query, 12000, 1);
            var finalSearch = ProductionPlanningEvidence.replay(query, 12000, 4096);
            var outcome = (ProductionPortfolioChoice.Result) finalSearch.result();
            assertEquals(state == held, initial.result() == null);
            assertEquals(ProductionPortfolioChoice.Assessment.CHECKED_OPTIONS, outcome.assessment());
            for (var result : List.of(initial, finalSearch)) {
                var selected = (ProductionPortfolioChoice.Result) result.result();
                long proposed = selected == null ? 0 : selected.alternatives().getFirst().allocation().quantities().entrySet().stream()
                        .filter(entry -> entry.getKey().startsWith("service:repair:" + worn.id().value() + "/"))
                        .mapToLong(Map.Entry::getValue).sum();
                assertEquals(state == held ? 0 : 1, proposed, () -> "advance count " + result.steps());
            }
            assertEquals(state == freed, choice.requests().stream().anyMatch(request -> request.maintenance().filter(worn::equals).isPresent()),
                    () -> diagnostic(choice));
            var plan = SettlementProductionPlanning.choose(rules, guardEconomy(0), input.stock(), input.stores(), tools,
                    List.of(person), household, List.of(state), List.of(), choice, tick);
            var next = plan.steps().stream().flatMap(step -> step.preparation().stream()).flatMap(order -> order.maintenance().stream()).toList();
            assertEquals(state == held ? List.of() : List.of(worn), next, () -> diagnostic(choice));
            if (state == freed) for (var profile : List.of(rules, FrontierRulesets.installed("frontier-v3-natural-solo-30-r16")))
                assertEquals(profile == rules ? Optional.empty() : Optional.of(worn), StationSupplyPlanning.prepare(profile, held, input.stock(), input.stores(),
                        List.of(first, second), List.of(person), choice, tick).flatMap(StationSupplyOrder::maintenance), "only the later rules plan ahead");
        }
        var later = FrontierRulesets.installed("frontier-v3-natural-solo-30-r16");
        for (var state : List.of(held, staged)) {
            var facts = new OwnedProductionDemand.Input(later, HOME, input.stock(), input.stores(), needs, List.of(first, second), household,
                    List.of(state), List.of(person), Map.of(), List.of(), tick, new SupplyPlanningWindow(96000));
            var choice = OwnedProductionDemand.calculateDomestic(facts, SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
            var plan = SettlementProductionPlanning.choose(later, guardEconomy(0), input.stock(), input.stores(), List.of(first, second),
                    List.of(person), household, List.of(state), List.of(), choice, tick);
            var next = plan.steps().stream().flatMap(step -> step.preparation().stream()).flatMap(order -> order.maintenance().stream()).toList();
            assertEquals(state == held ? List.of(worn) : List.of(), next, () -> "the forge plans one repair ahead, never two: " + diagnostic(choice));
        }
    }

    @Test void aLateRepairStillRestoresWorkBeyondTheFirstUnreachableDate() {
        var rules = FrontierRulesets.installed("frontier-v3-natural-twelve-r43");
        var held = batchStock(Map.of("minecraft:cobblestone", 1));
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), rules.residentLife());
        var forge = station("late_forge", ProductionEquipment.FORGE, ProductionStationSpec.Capability.FABRICATION);
        String kind = "minecraft:stone_axe";
        var definition = rules.tools().require(kind);
        long lead = rules.goodsTrade().supplyPlanning().require(kind).leadTicks();
        var item = new ExactItemStack(new SubjectId("item:local-axe"), HOME, kind, 1,
                new InventoryCustody.ContainerSlot(held.stores().getFirst().id(), 20),
                new ItemCondition(definition.durability(), definition.durability() - definition.maintenanceReserve()));
        var state = ExactEquipmentState.fresh(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.EXACT_CUSTODY, item.id()),
                item, Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION)));
        var need = new EquipmentDemand("forestry", List.of(rules.forestry().tool()), 1, 12, 160);
        var finite = new FiniteProductionCapacity(Map.of(item.id().value(), 0L), List.of(new FiniteProductionCapacity.Limit(1, 1)));
        for (long slack : List.of(0L, 1L, 3000L)) {
            var cut = new SupplyPlanner.Process("test:forest", "minecraft:oak_log", 1, Map.of(), 0, Map.of(), 0,
                    lead + slack, 160, 1, 160, Map.of(worker.id().value(), 4096L), 1, List.of(), Optional.of(finite));
            var input = new OwnedProductionDemand.Input(rules, HOME, held.stock(), held.stores(), List.of(need), List.of(state),
                    household, List.of(forge), List.of(worker), Map.of(), List.of(cut), 0, new SupplyPlanningWindow(96000))
                    .withSourceWitnesses(Map.of(cut.id(), timberQuote(cut, worker.id())));
            var proposal = OwnedProductionDemand.calculate(input);
            assertTrue(proposal.requests().stream().anyMatch(order -> order.maintenance().filter(item::equals).isPresent()),
                    () -> "slack=" + slack + " " + diagnostic(proposal));
        }
    }

    @ParameterizedTest @CsvSource({"false,8000,true", "true,8000,true", "false,78000,true", "false,8000,false"})
    void lateFieldServiceIsComparedAgainstAStockedRepairBeforeAnyMiningGrant(boolean onHand, long target, boolean quoted) {
        long horizon = 96000;
        boolean restored = onHand || quoted;
        var rules = FrontierRulesets.installed("frontier-v3-natural-twelve-r43");
        var workers = BOOTSTRAP.settlements().getFirst().residents().stream().limit(6)
                .map(value -> HumanPopulation.initialProfile(BOOTSTRAP, value, 0)).toList();
        var house = SettlementActivityState.fresh(HOUSE, workers.stream().map(ResidentProfile::id).toList(), rules.residentLife());
        var station = station("recovery_forge", ProductionEquipment.FORGE, ProductionStationSpec.Capability.FABRICATION);
        var oven = station("recovery_oven", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var opening = new HashMap<>(Map.of("minecraft:wheat", 12, "minecraft:oak_planks", 12));
        if (onHand) opening.put("minecraft:cobblestone", 1);
        var stock = batchStock(opening);
        var hoe = new ExactItemStack(new SubjectId("item:recovery-hoe"), HOME, "minecraft:stone_hoe", 1,
                new InventoryCustody.ContainerSlot(stock.stores().getFirst().id(), 6), new ItemCondition(131, 130));
        var owner = ExactEquipmentState.fresh(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.EXACT_CUSTODY, hoe.id()),
                hoe, Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION)));
        var demand = new EquipmentDemand("field", List.of(new ToolRequirement(ToolAbilities.TILL, 0, 1)), 1, 2, 150)
                .supporting(Set.of("minecraft:wheat"), ActorActivityKind.FIELD_HARVEST);
        var worker = workers.getLast();
        var work = Map.of(worker.id().value(), 48000L);
        long wave = target + rules.goodsTrade().supplyPlanning().commodities().get(hoe.itemKind()).leadTicks();
        var wear = List.of(new FiniteProductionCapacity.Limit(1, 2));
        var field = new CultivationProductionWitness(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.CULTIVATION, HOME),
                ResourceSiteKind.WHEAT_FIELD, 0, 0, 0, Map.of(new SubjectId("site:field"), 1L), 1000, work,
                List.of(new SupplyPlanner.OutputRelease(wave, 1)), List.of(new FiniteProductionCapacity.Limit(1, 120)),
                new FiniteProductionCapacity(Map.of(hoe.id().value(), 2L), wear), wear, List.of());
        var crop = new SupplyPlanner.Process(field.process(), field.item(), 1, Map.of(), 0, Map.of(), 0,
                wave, wave, 1, 120, work, 1, field.releases(), Optional.of(field.tools()), field.labourLimits());
        var tools = MiningToolRenewalTest.healthyTools().stream().map(item -> item.withCustody(
                new InventoryCustody.ContainerSlot(stock.stores().getFirst().id(), item.itemKind().endsWith("pickaxe") ? 7 : 8))).toList();
        var site = MiningToolRenewalTest.mines(BOOTSTRAP, 1, false, 1);
        var mine = OwnedMiningWork.capacity(rules, site, Map.of(workers.getFirst().id().value(), 48000L),
                cell -> 14000, ignored -> 0, tools, List.of(workers.getFirst()), 0);
        var stone = mine.processes().stream().filter(process -> process.product().equals("minecraft:cobblestone")).findFirst().orElseThrow();
        var equipment = new ArrayList<ExactEquipmentState>(List.of(owner));
        for (var tool : tools) equipment.add(ExactEquipmentState.fresh(
                new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.EXACT_CUSTODY, tool.id()),
                tool, Map.of(HOUSE, Set.of(ActorActivityKind.EXTRACTION))));
        var input = new OwnedProductionDemand.Input(rules, HOME, stock.stock(), stock.stores(), List.of(demand), equipment, house,
                List.of(station, oven), workers, Map.of(FoodCatalog.BREAD, 3L), quoted ? List.of(stone, crop) : List.of(crop), 0, new SupplyPlanningWindow(horizon))
                .withNearTermNeeds(Map.of(FoodCatalog.BREAD, new ProductionRequirement(1, 8000)))
                .withSourceWitnesses(quoted ? Map.of(stone.id(), mine.witnesses().get(stone.id()), crop.id(), field) : Map.of(crop.id(), field));
        var advice = OwnedProductionDemand.calculateDomestic(input, SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
        var prices = HouseholdServiceValuation.read(rules, advice.definition().orElseThrow().processes(), advice.coverage().orElseThrow());
        var portfolio = advice.portfolio().orElseThrow();
        var alternative = portfolio.alternative(0);
        var deadline = ProductionPlanningEvidence.requests(alternative).stream()
                .filter(root -> root.item().contains(hoe.id().value())).findFirst().orElseThrow().deadline();
        assertTrue(deadline == target, () -> "deadline=" + deadline + " release=" + stone.completionTicks(1)
                + " lead=" + rules.goodsTrade().supplyPlanning().commodities().get(hoe.itemKind()).leadTicks());
        var recovery = alternative.serviceDemands().stream().filter(d -> d.key().equals("equipment:field"))
                .findFirst().orElseThrow().recovery().orElseThrow();
        assertEquals(wave, recovery.gap().orElseThrow().afterTicks());
        assertEquals(horizon, recovery.horizon());
        assertEquals(target, recovery.targets().entrySet().stream().filter(e -> e.getKey().contains(hoe.id().value()))
                .findFirst().orElseThrow().getValue());
        var query = ProductionPlanningEvidence.portfolioInput(alternative, prices.unitValues());
        var first = ProductionPlanningEvidence.replay(query, 12000, 1);
        assertFalse(first.complete());
        var finalChoice = ProductionPlanningEvidence.replay(query, 12000, 4096);
        var small = ProductionPlanningEvidence.review(query, 6000, 1);
        assertFalse(small.replay().complete());
        assertTrue(small.probes().stream().anyMatch(probe -> probe.outcome().equals("IN_PROGRESS")));
        var diagnostic = ProductionPlanningEvidence.review(query, 12000, 4096);
        assertTrue(diagnostic.replay().complete());
        assertEquals(((ProductionPortfolioChoice.Result) finalChoice.result()).alternatives().getFirst().score(),
                ((ProductionPortfolioChoice.Result) diagnostic.replay().result()).alternatives().getFirst().score());
        var candidates = diagnostic.probes().stream().filter(probe -> !probe.fallback().isEmpty()).toList();
        assertFalse(candidates.isEmpty());
        assertTrue(candidates.stream().allMatch(probe -> probe.fallback().size() == 1
                && probe.prefix().keySet().equals(probe.fallback().keySet()) && probe.fallback().containsValue(horizon)));
        assertTrue(candidates.size() <= 4);
        assertTrue(diagnostic.probes().size() <= 16);
        assertEquals(target, ProductionPlanningEvidence.requests(alternative).stream()
                .filter(root -> root.item().contains(hoe.id().value())).findFirst().orElseThrow().deadline());
        var allocation = ((ProductionPortfolioChoice.Result) finalChoice.result()).alternatives().getFirst().allocation();
        var published = portfolio.project(allocation);
        var definition = published.definition().orElseThrow();
        assertEquals(1L, allocation.nearTerm().get(FoodCatalog.BREAD));
        assertEquals(3L, allocation.quantities().get(FoodCatalog.BREAD));
        assertEquals(restored ? 1L : 0L, allocation.quantities().entrySet().stream().filter(entry -> entry.getKey().contains(hoe.id().value()))
                .mapToLong(Map.Entry::getValue).sum(), () -> "deadline=" + deadline + " continued=" + allocation.quantities());
        var accepted = SettlementProductionPlanning.choose(rules, guardEconomy(0), stock.stock(), stock.stores(), equipment, workers,
                house, List.of(station, oven), List.of(), published, 0);
        var authorized = OwnedStockFixtures.fresh(STOCK, stock.stock().resources(),
                Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION), site.owner(), Set.of(ActorActivityKind.EXTRACTION)));
        var updated = authorized.apply(new ResourceAllocationChanged(STOCK,
                new OwnerOperationId(accepted.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, 1), accepted));
        assertEquals(restored && !onHand ? 1 : 0, accepted.sourceRequests().size());
        var receipts = io.farfrontier.palemirror.frontier.v3.model.supply.EquipmentServiceEvidence.selected(alternative, allocation);
        var repaired = receipts.stream().filter(proof -> proof.option().contains(hoe.id().value())).toList();
        assertEquals(restored ? 1 : 0, repaired.size());
        if (restored) {
            var returnPath = repaired.getFirst();
            assertEquals(OptionalLong.of(target), returnPath.target());
            assertEquals(io.farfrontier.palemirror.frontier.v3.model.supply.EquipmentServiceEvidence.Phase.RETURN_UNKNOWN, returnPath.phase());
            assertTrue(returnPath.usable().isEmpty(), "witnessed release at station alone cannot register a field return");
            if (!onHand) assertTrue(returnPath.issued() >= stone.completionTicks(1));
        }
        if (!onHand) assertTrue(accepted.steps().stream().flatMap(step -> step.preparation().stream())
                .filter(order -> order.maintenance().isPresent()).noneMatch(order -> accepted.operationAdmission(order).isPresent()));
        assertEquals(restored && !onHand ? 1 : 0, definition.sourceRequests().size());
        if (restored && !onHand) {
            var request = definition.sourceRequests().getFirst();
            assertEquals(stone.id(), request.witness().process());
            assertEquals(1, request.quantity());
            assertEquals(List.of(request), accepted.sourceRequests());
            var programme = accepted.materialProgramme().orElseThrow();
            assertTrue(programme.producers().values().stream().anyMatch(producer ->
                    producer instanceof ProductionMaterialProgramme.Source source && source.accepts(request.use())));
            assertTrue(programme.producers().values().stream().anyMatch(producer ->
                    producer instanceof ProductionMaterialProgramme.Station service && service.maintenanceTarget().equals(Optional.of(hoe.id()))));
            var balance = ProductionRemainder.capture(accepted, updated, Map.of(request.use(), 1L)).orElseThrow();
            assertTrue(ProductionRemainder.capture(accepted, updated, Map.of()).isEmpty());
            var afterDelivery = ProductionRemainder.capture(accepted, updated, Map.of(request.use(), 0L)).orElseThrow();
            assertTrue(balance.covers(afterDelivery));
            assertFalse(afterDelivery.covers(balance));
            assertEquals(balance.capturedAt(), afterDelivery.capturedAt());
            assertEquals(balance.stations(), afterDelivery.stations());
            assertEquals(List.of(request), MiningProductionRequests.read(updated, site));
            var receipt = MiningProductionContractTest.verifyFirstJob(updated, site, request, workers.getFirst(), tools, rules);
            var deposited = receipt.stores();
            var refreshed = OwnedStockFixtures.fresh(STOCK, deposited, authorized.controllers()).apply(
                    new ResourceAllocationChanged(STOCK, new OwnerOperationId(accepted.owner(),
                            OwnerOperationId.Kind.RESOURCE_ALLOCATE, 1), accepted));
            var after = new OwnedProductionDemand.Input(rules, HOME, refreshed, stock.stores(), List.of(demand), equipment, house,
                    List.of(station, oven), workers, Map.of(FoodCatalog.BREAD, 3L), List.of(crop), stone.completionTicks(1), new SupplyPlanningWindow(horizon));
            var owners = receipt.confirmed();
            var remaining = MiningProductionRequests.progress(request, refreshed, owners).remainingBatches();
            assertEquals(0L, remaining);
            var limits = MiningProductionRequests.constrain(accepted.sourceRequests(), refreshed, owners, ProductionExecutionProgramme.limits(published));
            assertEquals(0L, limits.getOrDefault(stone.id(), 0L));
            var renewed = OwnedProductionDemand.projectExecution(after, published, Map.of(), OwnedProductionDemand.TimedSupply.EMPTY, limits);
            var next = SettlementProductionPlanning.choose(rules, guardEconomy(0), refreshed, stock.stores(), equipment, workers,
                    house, List.of(station, oven), List.of(), renewed, stone.completionTicks(1));
            assertEquals(accepted.sourceRequests(), next.sourceRequests(), "the retained extraction proof must keep its original use");
            var renewedStock = OwnedStockFixtures.fresh(STOCK, deposited, authorized.controllers()).apply(
                    new ResourceAllocationChanged(STOCK, new OwnerOperationId(next.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, 1), next));
            assertTrue(ProductionRemainder.capture(next, renewedStock, Map.of(request.use(), remaining)).orElseThrow().sources().isEmpty());
            assertTrue(new MiningProductionRequests.Selection(renewedStock, owners)
                    .advance(io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.inline()).orElseThrow().isEmpty());
            var exact = next.steps().stream().flatMap(step -> step.preparation().stream())
                    .filter(order -> order.maintenance().equals(Optional.of(hoe))).findFirst().orElseThrow(() -> new AssertionError("requests=" + renewed.demand().requests() + " next=" + next.steps()));
            assertEquals(Map.of(stone.product(), 1), exact.materials());
            assertEquals(Optional.of(hoe), exact.maintenance());
            assertTrue(next.operationAdmission(exact).isPresent());
            var stoneLot = deposited.lots().values().stream().filter(lot -> lot.itemKind().equals(stone.product())).findFirst().orElseThrow();
            var inputAccount = deposited.accounts().values().stream().filter(account -> account.lotQuantities().containsKey(stoneLot.id()))
                    .findFirst().orElseThrow();
            var supplied = supplyRepair(deposited, inputAccount, stoneLot, workers.getLast().id(), station.station());
            var sources = new ArrayList<>(refreshed.sources().containers().values());
            sources.add(ResourceStockSource.fresh(STOCK, station.station().containerId()));
            var staged = ResourceStockState.fresh(STOCK, supplied, refreshed.controllers(), ResourceStockSources.fresh(sources))
                    .apply(new ResourceAllocationChanged(STOCK, new OwnerOperationId(next.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, 1), next));
            assertFalse(StationSupplyPlanning.maintenanceBacked(refreshed, hoe.id()));
            assertTrue(StationSupplyPlanning.maintenanceBacked(staged, hoe.id()));
            var prepared = station.prepared(exact).apply(station);
            assertTrue(StationSupplyPlanning.readyForMaintenanceDelivery(rules, prepared, staged, exact, 1000));
            assertFalse(StationSupplyPlanning.ready(rules, prepared, staged, equipment, 1000, stone.completionTicks(1)));
            var fixed = ProductionStationOwnerTest.verifyMinedRepair(station, hoe, staged, stoneLot, exact, rules, HOUSE, workers.getLast().id());
            assertEquals(hoe.id(), fixed.item().id());
            var current = new ArrayList<>(equipment);
            current.remove(owner);
            current.add(fixed);
            var rechecked = new OwnedProductionDemand.Input(rules, HOME, staged, stock.stores(), List.of(demand), current, house,
                    List.of(station, oven), workers, Map.of(FoodCatalog.BREAD, 3L), List.of(crop), stone.completionTicks(1), new SupplyPlanningWindow(horizon));
            var stale = OwnedProductionDemand.projectExecution(rechecked, published, Map.of(), OwnedProductionDemand.TimedSupply.EMPTY, limits);
            assertTrue(stale.demand().requests().stream().noneMatch(job -> job.maintenance().isPresent()),
                    "a later exact condition invalidates the spent repair even if its old proposal arrives again");
            useRepairedFieldTool(owner, fixed, staged, station.station(), workers.getFirst().id(), rules);
        }
    }

    private static void useRepairedFieldTool(ExactEquipmentState worn, ExactEquipmentState repaired, ResourceStockState stock,
            ProductionStationSpec station, SubjectId farmer, FrontierRuleset rules) {
        var fields = new CanonicalOwnerId(HOUSE.world(), CanonicalOwnerId.Kind.CULTIVATION, HOME);
        var acquire = new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(HOUSE.world(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, farmer),
                new OwnerOperationId(fields, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.FIELD_HARVEST, new SubjectId("field-work:resumed"),
                        ActorActivityCapability.Interruption.RETAIN_CONTINUATION), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var grant = new ResidentAuthorityState.Grant(acquire, acquire.successor());
        var endpoint = new ShipmentEndpoint.ProductionPort(HOME, station, ActorContainerItemOrder.StationPort.OUTPUT, station.workerStation());
        var field = CultivationSurfaceTest.recoveryField(grant, station.workerStation());
        assertEquals(0, CultivationStart.staffable(field, stock, rules, List.of(worn), Set.of(), 2, ignored -> true));
        assertEquals(0, CultivationStart.staffable(field, stock, rules, List.of(repaired), Set.of(), 2, ignored -> false));
        assertEquals(1, CultivationStart.staffable(field, stock, rules, List.of(repaired), Set.of(), 2, ignored -> true));
        var claim = OwnedFieldEquipmentVisit.reserve(repaired, grant, endpoint, 2);
        var loan = repaired.apply(claim);
        var physical = new CanonicalOwnerId(HOUSE.world(), CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, farmer);
        var body = new ActorBodyOwnerState(new ActorBodyState(physical, ActorLocation.standingOn(station.workerStation(), ActorKind.RESIDENT,
                UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
        var cold = new OwnedWorkEffect.ColdResult(body, new ActorBodyTravel.Vacancy(physical, ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
        var source = stock.sources().containers().get(station.containerId());
        var exact = new ContainerExactImage(stock.owner(), source.container(),
                Map.of(station.outputSlot(), new ContainerExactImage.Entry(loan.owner(), loan.item())));
        var publisher = new CanonicalOwnerId(HOUSE.world(), CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, HOME);
        var capacity = new ColdContainerCapacity(publisher, source, station.compartmentLayout(), exact.slots().keySet());
        var take = OwnedFieldEquipmentVisit.coldTransfer(loan, grant, claim.operation(), cold, source, exact, capacity, endpoint,
                station.outputSlot(), ActorContainerItemOrder.Direction.TAKE, 3);
        var locked = stock.apply(new ResourceStockSourceChange.ColdHeld(take.source().source(), take.source().operation(), take.source()));
        var lease = locked.sources().containers().get(station.containerId()).coldLease().orElseThrow();
        var issued = loan.apply(take).apply(new ColdEquipmentUse.Applied(take, lease));
        assertFalse(issued.permitsPrivateHand(farmer));
        var unlocked = locked.apply(new ResourceStockSourceChange.ColdReleased(locked.sources().containers().get(station.containerId()),
                new OwnerOperationId(loan.owner(), OwnerOperationId.Kind.CONTAINER_COLD_RELEASE, take.source().operation().sequence()), lease));
        var held = issued.apply(new ColdEquipmentUse.Closed(take, true));
        assertTrue(unlocked.sources().containers().get(station.containerId()).coldLease().isEmpty());
        assertTrue(held.permitsPrivateHand(farmer));
        assertEquals(new InventoryCustody.Actor(farmer), held.item().custody());
        CultivationSurfaceTest.verifyRecoveredCell(field, grant, held, unlocked, cold, claim, endpoint, BOOTSTRAP);
    }

    private static FungibleResourceLedger supplyRepair(FungibleResourceLedger stored, CustodyAccount source, ResourceLot lot,
            SubjectId actor, ProductionStationSpec station) {
        var id = new SubjectId("delivery:hoe-repair");
        var pocket = new ActorItemSlot.Pocket(0);
        var carried = new ResourceCustody.Actor(actor);
        var account = new SubjectId("account:repair-courier");
        var input = station.custody(ActorContainerItemOrder.StationPort.INPUT);
        var take = new ActorContainerItemOrder(id, actor, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(source.id(), source.custody(), account, carried, Optional.empty(),
                        lot.itemKind(), Map.of(lot.id(), 1)), new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(((ResourceCustody.Container) source.custody()).containerId()), FLOOR, pocket, 2, 1);
        var place = new ActorContainerItemOrder(id, actor, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(account, carried, ContainerResourceAccounts.id(input), input,
                        Optional.empty(), lot.itemKind(), Map.of(lot.id(), 1)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(station, ActorContainerItemOrder.StationPort.INPUT),
                station.workerStation(), pocket, 4, 1);
        var trip = new CargoTrip(take, place);
        var delivered = stored.transferActorOrderCold(trip.take()).transferActorOrderCold(trip.place());
        assertEquals(1, delivered.accounts().get(ContainerResourceAccounts.id(input)).lotQuantities().get(lot.id()));
        return delivered;
    }

    @Test void twoSticksAndFourStonesDistinguishRestoringAnExistingHoeFromMakingAnAxe() {
        var rules = FrontierRulesets.installed("frontier-v3-natural-twelve-r43");
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), rules.residentLife());
        var forge = station("hearth_forge", ProductionEquipment.FORGE, ProductionStationSpec.Capability.FABRICATION);
        var field = new EquipmentDemand("field", List.of(new ToolRequirement(ToolAbilities.TILL, 0, 1)), 1, 30, 150);
        var logs = new EquipmentDemand("forestry", List.of(rules.forestry().tool()), 1, 30, 150);
        var stock = batchStock(Map.of("minecraft:stick", 2, "minecraft:cobblestone", 4));
        var worn = new ExactItemStack(new SubjectId("item:hearth-hoe"), HOME, "minecraft:stone_hoe", 1,
                new InventoryCustody.ContainerSlot(stock.stores().getFirst().id(), 20), new ItemCondition(131, 130));
        var owner = ExactEquipmentState.fresh(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.EXACT_CUSTODY, worn.id()),
                worn, Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION)));
        for (var needs : List.of(List.of(field), List.of(logs), List.of(field, logs))) {
            var input = new OwnedProductionDemand.Input(rules, HOME, stock.stock(), stock.stores(), needs, List.of(owner), household,
                    List.of(forge), List.of(worker), Map.of(), List.of(), 0, new SupplyPlanningWindow(96000));
            var advice = OwnedProductionDemand.calculateDomestic(input, SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
            var values = HouseholdServiceValuation.read(rules, advice.definition().orElseThrow().processes(), advice.coverage().orElseThrow());
            var query = ProductionPlanningEvidence.portfolioInput(advice.portfolio().orElseThrow().alternative(0), values.unitValues());
            var initial = ProductionPlanningEvidence.replay(query, 12000, 1);
            var full = ProductionPlanningEvidence.replay(query, 12000, 4096);
            var selected = (ProductionPortfolioChoice.Result) full.result();
            var quantities = selected.alternatives().getFirst().allocation().quantities();
            long repairs = quantities.entrySet().stream().filter(entry -> entry.getKey().startsWith("service:repair:" + worn.id().value() + "/"))
                    .mapToLong(Map.Entry::getValue).sum();
            assertEquals(needs.contains(field) ? 1 : 0, repairs, () -> diagnostic(advice));
            assertEquals(needs.contains(logs) ? 1 : 0, quantities.getOrDefault("minecraft:stone_axe", 0L), () -> diagnostic(advice));
            assertEquals(ProductionPortfolioChoice.Assessment.CHECKED_OPTIONS, selected.assessment());
            if (initial.result() != null) {
                var prefix = ((ProductionPortfolioChoice.Result) initial.result()).alternatives().getFirst().allocation().quantities();
                assertTrue(prefix.getOrDefault("minecraft:stone_axe", 0L) <= (needs.contains(logs) ? 1 : 0));
                assertTrue(prefix.entrySet().stream().filter(entry -> entry.getKey().startsWith("service:repair:"))
                        .mapToLong(Map.Entry::getValue).sum() <= (needs.contains(field) ? 1 : 0));
            }
            var plan = SettlementProductionPlanning.choose(rules, guardEconomy(0), stock.stock(), stock.stores(),
                    List.of(owner), List.of(worker), household, List.of(forge), List.of(), advice, 0);
            assertEquals(1L, plan.steps().stream().filter(step -> step.preparation().isPresent()).count());
        }
    }

    @Test void selectedRepairKeepsItsStationTargetAndMaterialAcrossExecutionProjection() {
        var rules = FrontierRulesets.installed("frontier-v3-natural-twelve-r43");
        String spruce = "minecraft:spruce_planks", oak = "minecraft:oak_planks";
        var captured = batchStock(Map.of(spruce, 1));
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), rules.residentLife());
        var tool = new ExactItemStack(new SubjectId("item:selected-repair"), HOME, "minecraft:wooden_hoe", 1,
                new InventoryCustody.ContainerSlot(captured.stores().getFirst().id(), 20), new ItemCondition(59, 58));
        var gear = ExactEquipmentState.fresh(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.EXACT_CUSTODY, tool.id()),
                tool, Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION)));
        var needs = List.of(new EquipmentDemand("field", List.of(new ToolRequirement(ToolAbilities.TILL, 0, 1)), 1, 20, 100));
        var forges = List.of(station("repair_a", ProductionEquipment.FORGE, ProductionStationSpec.Capability.FABRICATION),
                station("repair_b", ProductionEquipment.FORGE, ProductionStationSpec.Capability.FABRICATION));
        var input = new OwnedProductionDemand.Input(rules, HOME, captured.stock(), captured.stores(), needs, List.of(gear),
                household, forges, List.of(worker), Map.of(), List.of(), 0, new SupplyPlanningWindow(24000));
        var proposal = OwnedProductionDemand.calculate(input);
        var repair = proposal.requests().stream().filter(request -> request.maintenance().isPresent()).findFirst().orElseThrow();
        var witness = proposal.workplaces().stream().filter(value -> value.maintenanceTarget().filter(tool.id()::equals).isPresent()).findFirst().orElseThrow();
        assertEquals(Map.of(spruce, 1L), witness.materials());
        // A newly available alternative must not rewrite the already selected service.
        var current = batchStock(Map.of(spruce, 1, oak, 4));
        var now = new OwnedProductionDemand.Input(rules, HOME, current.stock(), current.stores(), needs, List.of(gear),
                household, forges, List.of(worker), Map.of(), List.of(), 1, new SupplyPlanningWindow(24000));
        var continuation = new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPlanningContinuation();
        var execution = continuation.advance(() -> OwnedProductionDemand.projectExecution(now, proposal, Map.of(), OwnedProductionDemand.TimedSupply.EMPTY)).orElseThrow();
        assertEquals(0, continuation.progress().uniqueQueries(), "continuation cannot launch another optimization");
        var projected = execution.demand().workplaces().stream().filter(value -> value.maintenanceTarget().filter(tool.id()::equals).isPresent()).findFirst().orElseThrow();
        assertEquals(witness.key(), projected.key()); assertEquals(witness.materials(), projected.materials());
        assertTrue(projected.releases().isEmpty(), "old forecast dates do not authorize or delay current work");
        var plan = SettlementProductionPlanning.choose(rules, guardEconomy(0), current.stock(), current.stores(), List.of(gear),
                List.of(worker), household, forges, List.of(), execution, 1);
        var order = plan.steps().stream().flatMap(step -> step.preparation().stream()).filter(value -> value.maintenance().isPresent()).findFirst().orElseThrow();
        assertEquals(witness.station(), order.producer().subject());
        assertEquals(Optional.of(tool), order.maintenance()); assertEquals(Map.of(spruce, 1), order.materials());
        assertEquals(1, plan.steps().stream().flatMap(step -> step.preparation().stream()).filter(value -> value.maintenance().isPresent()).count());
        var missing = batchStock(Map.of(oak, 4));
        assertTrue(StationSupplyPlanning.prepare(rules, forges.stream().filter(value -> value.station().id().equals(witness.station())).findFirst().orElseThrow(),
                missing.stock(), missing.stores(), List.of(gear), List.of(worker), execution.demand(), 1).isEmpty(),
                "a legal alternative is not the material funded by this repair");
        // Another item with the same recipe cannot borrow this service's witness.
        var other = new ExactItemStack(new SubjectId("item:other-repair"), HOME, tool.itemKind(), 1, tool.custody(), tool.condition());
        var otherRequest = new OwnedProductionDemand.Request(repair.recipe(), 1, true, Optional.of(other));
        var unrelated = new OwnedProductionDemand.Result(List.of(otherRequest), Map.of(), Map.of(), List.of(), proposal.supply(), proposal.valuation(),
                List.of(), Map.of(), Map.of(), List.of(), List.of(), IndependentFoodSupply.EMPTY, Map.of(), List.of(), Optional.empty(), List.of(witness), Set.of());
        assertTrue(forges.stream().allMatch(forge -> StationSupplyPlanning.prepare(rules, forge, current.stock(), current.stores(), List.of(),
                List.of(worker), unrelated, 1).isEmpty()));
        var admitted = current.stock().apply(new ResourceAllocationChanged(STOCK,
                new OwnerOperationId(plan.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, plan.sequence()), plan));
        var resumed = SettlementProductionPlanning.choose(rules, guardEconomy(0), admitted, current.stores(), List.of(gear),
                List.of(worker), household, forges, List.of(), unrelated, 2);
        assertEquals(Optional.of(order), resumed.step(order.producer()).flatMap(SettlementProductionPlan.Step::preparation),
                "stock admission survives before the station and economy have published this order");
        var changed = ExactEquipmentState.fresh(gear.owner(), new ExactItemStack(tool.id(), HOME, tool.itemKind(), 1, tool.custody(),
                new ItemCondition(59, 57)), Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION)));
        var invalid = new OwnedProductionDemand.Input(rules, HOME, current.stock(), current.stores(), needs, List.of(changed),
                household, forges, List.of(worker), Map.of(), List.of(), 2, new SupplyPlanningWindow(24000));
        var cancelled = OwnedProductionDemand.projectExecution(invalid, proposal, Map.of(), OwnedProductionDemand.TimedSupply.EMPTY).demand();
        assertTrue(cancelled.requests().stream().noneMatch(value -> value.maintenance().isPresent()));
        assertTrue(cancelled.workplaces().stream().noneMatch(value -> value.maintenanceTarget().isPresent()));
        assertEquals(Math.max(0, proposal.targets().getOrDefault(spruce, 0L) - 1), cancelled.targets().getOrDefault(spruce, 0L),
                "cancelling the service removes its selected spruce requirement, not a newly priced oak alternative");
    }

    @Test void repairUsesOneFreeWornTargetAndCannotConsumeAnotherActivitiesLoan() {
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var before = new ExactItemStack(new SubjectId("item:worn-hoe"), HOME, "minecraft:stone_hoe", 1, new InventoryCustody.ContainerSlot(STORE, 0), new ItemCondition(131, 130));
        var owner = new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.EXACT_CUSTODY, before.id());
        var store = ContainerRecord.storage(STORE, HOME, 27, StorageBlockKind.BARREL, new ResourceStoragePolicy(
                new ShipmentEndpoint.Storage(HOME, STORE, FLOOR, Optional.empty(), FLOOR), ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE));
        var surface = new ContainerSurface(STORE, FLOOR.support().offset(0, 1, 0), ContainerSurfaceStatus.ACTIVE);
        var custody = new PhysicalCustodyLease(ReferenceContainerCustody.scopeId(STORE), STORE, ReferenceContainerCustody.PROVIDER_ID, 1, 0, 0, PhysicalCustodyLeaseStatus.ACQUIRED, null);
        var item = new ExactEquipmentGenesis(before, store, surface, custody).initial(BOOTSTRAP.worldId());
        var need = new EquipmentDemand("field", List.of(new ToolRequirement(ToolAbilities.TILL, 0, 1)), 1, 20, 10);
        var selected = demand(Map.of("minecraft:cobblestone", 1), new ResourceCustody.Container(STORE), need, false, List.of(item));
        var repair = selected.requests().stream().filter(value -> value.recipe().outcome() instanceof ProductionRecipeOutcome.Repair).findFirst().orElseThrow();
        assertEquals(Optional.of(before), repair.maintenance()); assertEquals(1, repair.batches()); assertTrue(repair.inputsReady());
        var advice = selected.portfolio().orElseThrow();
        var chosen = ProductionPortfolioChoice.optimize(new ProductionPortfolioChoice.Alternative(advice.problem(), advice.credits(),
                advice.limits(), 0, advice.essentialServices(), advice.serviceDemands()), Map.of("minecraft:stone_hoe", 1_000_000_000L));
        var projected = advice.project(chosen.alternatives().getFirst().allocation());
        assertEquals(List.of(before), projected.requests().stream().flatMap(request -> request.maintenance().stream()).toList(),
                () -> "services=" + advice.serviceDemands() + "; quantities=" + chosen.alternatives().getFirst().allocation().quantities() + "; " + diagnostic(projected));
        assertTrue(projected.chain().stream().noneMatch(process -> process.product().startsWith("service:")));
        assertTrue(projected.targets().keySet().stream().noneMatch(key -> key.startsWith("service:")));
        assertTrue(projected.rawShortfalls().keySet().stream().noneMatch(key -> key.startsWith("service:")));
        assertEquals(130, item.item().condition().damage(), "a solver witness cannot apply a repair");
        var unfunded = demand(Map.of("minecraft:stick", 1), new ResourceCustody.Container(STORE), need, false, List.of(item));
        assertTrue(unfunded.requests().stream().noneMatch(request -> request.maintenance().isPresent()),
                "an unselected repair wish cannot issue a canonical maintenance allowance");
        assertTrue(unfunded.supply().demands().values().stream().allMatch(value -> value.production() == 0 && value.recoveryProduction() == 0),
                "unfunded alternatives must not remain production work after projecting the actual witness");
        assertTrue(unfunded.withoutPortfolio().quotingSupply().demands().entrySet().stream().anyMatch(entry -> RULES.tools().find(entry.getKey()).isPresent()
                && entry.getValue().purchase() > 0), "no feasible local tool must not withdraw the inquiry for a compatible replacement");
        assertEquals(unfunded.supply().inputRequirements(), unfunded.quotingSupply().inputRequirements(),
                "discovery cannot protect or allocate inputs for all unselected alternatives");

        var authority = new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, worker.id());
        var acquire = new ResidentAuthorityChange.Acquire(authority, new OwnerOperationId(HOUSE, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.PRODUCTION, new SubjectId("work:other"), ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var borrowed = item.apply(new ExactEquipmentChange.Reserve(owner, new OwnerOperationId(HOUSE, OwnerOperationId.Kind.EQUIPMENT_RESERVE, 1), 0, before, acquire,
                new ShipmentEndpoint.Storage(HOME, STORE, FLOOR, Optional.empty(), FLOOR)));
        assertTrue(demand(Map.of("minecraft:cobblestone", 1), new ResourceCustody.Container(STORE), need, false, List.of(borrowed)).requests().stream()
                .noneMatch(value -> value.maintenance().isPresent()), "repair must not steal a retained loan");
    }
    private record BatchStock(ResourceStockState stock, List<ContainerRecord> stores) { }
    private static List<EquipmentDemand> guardNeeds(int count) {
        return OwnedGuardEquipmentDemand.read(guardEconomy(count),
                GuardRecruitmentState.fresh(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, HOME), RULES));
    }
    @Test void equipmentWearKeepsAnUnmetOrderButAnotherCompletedUnitRequiresReconfirmation() {
        var policy = guardNeeds(2).getFirst();
        var first = new EquipmentDemand("first-post", policy.requirements(), 1, Optional.empty(), policy.acquisition());
        var second = new EquipmentDemand("second-post", policy.requirements(), 1, Optional.empty(), policy.acquisition());
        var needs = List.of(first, second);
        var condition = RULES.tools().require("minecraft:iron_sword").pristine();
        var unit = new EquipmentStockProjection.Unit(new SubjectId("item:first-sword"), "minecraft:iron_sword", condition);
        var deficits = EquipmentStockProjection.deficits(RULES.tools(), List.of(unit), needs);
        assertEquals(1, deficits.size()); assertEquals(second, deficits.getFirst().demand());
        assertTrue(new ProductionEquipmentCoverage(List.of(unit), List.of(unit)).stillNeeds(RULES.tools(), needs, deficits),
                "the first post still owns its coverage; it cannot cover the second post again");
        var worn = new EquipmentStockProjection.Unit(unit.id(), unit.kind(), condition.wear(1));
        assertTrue(new ProductionEquipmentCoverage(List.of(worn), List.of(worn)).stillNeeds(RULES.tools(), needs, deficits));
        var made = new EquipmentStockProjection.Unit(new SubjectId("item:second-sword"), unit.kind(), condition);
        assertFalse(new ProductionEquipmentCoverage(List.of(unit, made), List.of(unit, made)).stillNeeds(RULES.tools(), needs, deficits),
                "a completed or already backed unit must retire the old duplicate request");
    }
    private static SettlementEconomyState guardEconomy(int count) {
        return new SettlementEconomyState(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME),
                0, ResidentWorkPermissions.none(), count, 0, Optional.empty(), Optional.empty());
    }
    private static OwnedProductionDemand.Result weapons(BatchStock input, List<ExactEquipmentState> equipment) {
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        return OwnedProductionDemand.calculate(new OwnedProductionDemand.Input(RULES, HOME, input.stock(), input.stores(), guardNeeds(2), equipment,
                SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife()),
                List.of(station("forge", ProductionEquipment.FORGE, ProductionStationSpec.Capability.FABRICATION),
                        station("wood", ProductionEquipment.WOODWORKING, ProductionStationSpec.Capability.WOODWORKING)), List.of(worker), Map.of(), List.of(), 0, new SupplyPlanningWindow(RULES.residentLife().dayTicks())));
    }
    private static ExactEquipmentState weapon(String kind, int damage, InventoryCustody custody) {
        var id = new SubjectId("item:test-" + kind.replace(':', '-'));
        return ExactEquipmentState.fresh(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.EXACT_CUSTODY, id),
                new ExactItemStack(id, HOME, kind, 1, custody, new ItemCondition(RULES.tools().require(kind).pristine().maximumDamage(), damage)),
                Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION),
                        new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, HOME), Set.of(ActorActivityKind.GUARD)));
    }
    @ParameterizedTest @ValueSource(strings = {"oak", "spruce", "birch", "acacia", "dark_oak", "cherry", "jungle"})
    void unarmedFundedPlacesDemandWeaponsButCarriedWeaponsCoverTheirOwnCapabilityOnce(String species) {
        var input = batchStock(Map.of("minecraft:iron_ingot", 8, "minecraft:stick", 16, "minecraft:" + species + "_planks", 4, "minecraft:string", 8, "minecraft:coal", 64));
        assertTrue(guardNeeds(0).isEmpty(), "no funded guard place must not create weapon production");
        var absent = weapons(input, List.of());
        for (var kind : List.of("minecraft:iron_sword", "minecraft:crossbow")) {
            var request = absent.requests().stream().filter(value -> value.recipe().product().itemKind().equals(kind)).findFirst().orElseThrow();
            assertEquals(1, request.batches()); assertTrue(request.inputsReady());
        }
        var sword = weapon("minecraft:iron_sword", 0, new InventoryCustody.Actor(BOOTSTRAP.settlements().getFirst().residents().getFirst().id()));
        var bow = weapon("minecraft:crossbow", 0, new InventoryCustody.ContainerSlot(input.stores().getFirst().id(), 10));
        assertTrue(weapons(input, List.of(sword, bow)).requests().isEmpty(), "carried and stored weapons cover the funded places without spares");
        var missingBow = weapons(input, List.of(sword, sword));
        assertTrue(missingBow.requests().stream().anyMatch(value -> value.recipe().product().itemKind().equals("minecraft:crossbow")),
                "a duplicate publication or a melee weapon cannot cover a ranged place");
    }
    @Test void aReturnedUnserviceableWeaponCanBeRepairedWithoutInventingAnotherExactItem() {
        var input = batchStock(Map.of("minecraft:iron_ingot", 1, "minecraft:coal", 64));
        var store = input.stores().getFirst().id();
        var sword = weapon("minecraft:iron_sword", 249, new InventoryCustody.ContainerSlot(store, 9));
        var bow = weapon("minecraft:crossbow", 0, new InventoryCustody.ContainerSlot(store, 10));
        var result = weapons(input, List.of(sword, bow));
        var repair = result.requests().stream().filter(value -> value.maintenance().isPresent()).findFirst().orElseThrow();
        assertEquals(Optional.of(sword.item()), repair.maintenance()); assertEquals("pale_mirror:repair_iron_sword", repair.recipe().id().value());
        assertTrue(repair.inputsReady()); assertEquals(1, repair.batches());
        assertEquals(249, sword.item().condition().damage(), "demand projection cannot repair the actual item");
        var advice = result.portfolio().orElseThrow();
        var common = ProductionPortfolioChoice.optimize(new ProductionPortfolioChoice.Alternative(advice.problem(), advice.credits(),
                advice.limits(), 0, advice.essentialServices(), advice.serviceDemands()), Map.of("minecraft:iron_sword", 1_000_000_000L));
        var selected = advice.project(common.alternatives().getFirst().allocation());
        assertEquals(List.of(sword.item()), selected.requests().stream().flatMap(request -> request.maintenance().stream()).toList(),
                "a concurrent weapon need retains its unit value even without a forecast of work wear");
        assertEquals(249, sword.item().condition().damage());

    }
    @SafeVarargs
    private static BatchStock batchStock(Map<String, Integer>... warehouses) {
        var lots = new TreeMap<SubjectId, ResourceLot>(); var accounts = new TreeMap<SubjectId, CustodyAccount>(); var stores = new ArrayList<ContainerRecord>();
        for (int i = 0; i < warehouses.length; i++) {
            var store = new SubjectId("container:batch-" + i); var quantities = new TreeMap<SubjectId, Integer>();
            warehouses[i].forEach((kind, count) -> {
                var id = new SubjectId("lot:batch-" + lots.size()); lots.put(id, new ResourceLot(id, HOME, kind, count, "finite-test-input", List.of())); quantities.put(id, count);
            });
            var account = new SubjectId("custody:batch-" + i); accounts.put(account, new CustodyAccount(account, new ResourceCustody.Container(store), quantities, Map.of()));
            stores.add(ContainerRecord.storage(store, HOME, 27, StorageBlockKind.BARREL, new ResourceStoragePolicy(
                    new ShipmentEndpoint.Storage(HOME, store, FLOOR, Optional.empty(), FLOOR), ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE)));
        }
        return new BatchStock(OwnedStockFixtures.fresh(STOCK, new FungibleResourceLedger(lots, Map.of(), accounts, Map.of()), Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION))), stores);
    }
    private static ResourceStockState loadedOven(BatchStock fixture, ProductionStationOwnerState oven) {
        var ledger = fixture.stock().resources();
        for (var entry : Map.of("minecraft:wheat", ActorContainerItemOrder.StationPort.INPUT,
                "minecraft:coal", ActorContainerItemOrder.StationPort.FUEL).entrySet()) {
            var lot = ledger.lots().values().stream().filter(value -> value.itemKind().equals(entry.getKey())).findFirst().orElseThrow().id();
            var source = ledger.accounts().values().stream().filter(value -> value.lotQuantities().containsKey(lot)).findFirst().orElseThrow();
            var custody = oven.station().custody(entry.getValue());
            ledger = ledger.transferToNewAccount(source.id(), new CustodyAccount(ContainerResourceAccounts.id(custody), custody,
                    Map.of(lot, source.lotQuantities().get(lot)), Map.of()));
        }
        return OwnedStockFixtures.fresh(STOCK, ledger, fixture.stock().controllers());
    }
    @Test void aDeclinedSuppliedOrderCannotEraseItsChosenReplacementDuringPhysicalProjection() {
        var f = batchStock(Map.of("minecraft:wheat", 3, "minecraft:coal", 1));
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var oven = station("declined_completion", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var order = new StationSupplyOrder(oven.owner(), 1, BakeryRecipes.BREAD, 1, Map.of("minecraft:wheat", 3), Optional.empty(), new SubjectId("lot:declined-bread"));
        oven = oven.prepared(order).apply(oven); var stock = loadedOven(f, oven);
        var input = new OwnedProductionDemand.Input(RULES, HOME, stock, f.stores(), List.of(), List.of(), household,
                List.of(oven), List.of(worker), Map.of(FoodCatalog.BREAD, 4L), List.of(), 0, new SupplyPlanningWindow(24000));
        var market = new SourcingMarket(1_000, 0, Map.of(), List.of(new SourcingMarket.Offer("replacement-bread", FoodCatalog.BREAD, 64, 1, 1, 1, 0)));
        var chosen = OwnedProductionDemand.calculateDomestic(input, market, Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
        assertTrue(chosen.definition().orElseThrow().completions().isEmpty(), "exercise choosing the ready replacement instead of the supplied order");
        assertTrue(chosen.supply().preferredPurchaseQuantities().getOrDefault(FoodCatalog.BREAD, 0L) > 0);
        var execution = OwnedProductionDemand.projectExecution(input, chosen, Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
        assertEquals(chosen.supply().preferredPurchaseQuantities(), execution.demand().supply().preferredPurchaseQuantities(),
                "an unselected old promise cannot replace the selected import during re-netting");
        assertFalse(execution.continuing().contains(order.output()));
        var plan = SettlementProductionPlanning.choose(RULES, guardEconomy(0), stock, f.stores(), List.of(), List.of(worker), household,
                List.of(oven), List.of(), execution, 0);
        assertTrue(plan.steps().stream().noneMatch(step -> step.id().equals(order.output()) && step.phase() == SettlementProductionPlan.Phase.SUPPLY));
        assertEquals(3, stock.resources().totalQuantity(HOME, "minecraft:wheat"));
    }
    @Test void anEarlyPrefixOfAnExistingOrderIsNotCountedAgainAsNewProgrammeAllowance() {
        var f = batchStock(Map.of("minecraft:wheat", 63, "minecraft:coal", 8));
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var oven = station("partial_completion", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var recipe = RULES.production().require(BakeryRecipes.BREAD);
        var order = new StationSupplyOrder(oven.owner(), 1, recipe.id(), 21, Map.of("minecraft:wheat", 63), Optional.empty(), new SubjectId("lot:partial-bread"));
        oven = oven.prepared(order).apply(oven); var stock = loadedOven(f, oven);
        long first = Math.ceilDiv(RULES.workCatalog().require(FoodCatalog.BREAD, WorkOperation.PRODUCE).workUnits() * 1000L,
                StationSupplyPlanning.provisioningSpeed(RULES, recipe, List.of(worker)));
        var commitments = ProductionCommitments.NONE.protectUrgent(List.of(new EconomicCoverageFloor(FoodCatalog.BREAD, 1, first, 0)));
        var input = new OwnedProductionDemand.Input(RULES, HOME, stock, f.stores(), List.of(), List.of(), household,
                List.of(oven), List.of(worker), Map.of(FoodCatalog.BREAD, 21L), List.of(), 0, new SupplyPlanningWindow(24000), Map.of(), commitments);
        var chosen = OwnedProductionDemand.calculateDomestic(input, SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
        assertEquals(1, chosen.definition().orElseThrow().completions().getFirst().nextBatches());
        assertEquals(20, ProductionExecutionProgramme.limits(chosen).get(recipe.id().value()));
        var execution = OwnedProductionDemand.projectExecution(input, chosen, Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
        assertEquals(20, execution.demand().chain().stream().filter(value -> value.process().equals(recipe.id().value())).mapToLong(value -> value.batches()).sum());
        assertEquals(20, ProductionExecutionProgramme.limits(execution.demand()).get(recipe.id().value()), "physical projection already excluded its existing prefix");
    }
    @Test void firstDatedReleaseCapsManufactureWithoutTurningTheHorizonIntoOneAtomicBatch() {
        var recipe = RULES.production().require(BakeryRecipes.BREAD);
        var process = new SupplyPlanner.Process(recipe.id().value(), FoodCatalog.BREAD, 1, Map.of("minecraft:wheat", 3),
                0, Map.of(), 0, 0, 10, 20);
        var totals = Map.of(FoodCatalog.BREAD, 0L, "minecraft:wheat", 60L);
        var chain = new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation(List.of(process), totals, Map.of(), Map.of(), Map.of(),
                Map.of(FoodCatalog.BREAD, 1L, "minecraft:wheat", 1L));
        var selected = chain.allocateWithDeadlines(List.of(new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.Request(FoodCatalog.BREAD, 20, 1000, Set.of(process.id()), 0)),
                List.of(new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.Request(FoodCatalog.BREAD, 2, 30, Set.of(process.id()), 0))).next();
        var releases = selected.releases();
        assertEquals(20, releases.stream().mapToLong(io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.Release::batches).sum());
        assertTrue(releases.stream().filter(release -> release.releasedAt() <= 30).mapToLong(io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.Release::batches).sum() >= 2);
        var oven = station("dated_oven", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var dated = releases.stream().map(release -> new ProductionWorkplace.Release(release.batches(), 1000 + release.startsAt(), 1000 + release.releasedAt(), release.inputs(), release.fuels())).toList();
        var workplace = new ProductionWorkplace(oven.station().id(), recipe.id().value(), 20, Map.of("minecraft:wheat", 60L), Map.of("minecraft:coal", 20L), dated);
        var demand = new OwnedProductionDemand.Result(List.of(new OwnedProductionDemand.Request(recipe, 20, true)), Map.of(), Map.of(), List.of(),
                new SupplyPlanner.Plan(Map.of()), new GoodsProductionPricing.Assessment(Map.of(), Map.of(), List.of()), selected.plannedProcesses(), Map.of(FoodCatalog.BREAD, 20L),
                Map.of(), List.of(), List.of(), IndependentFoodSupply.EMPTY, Map.of(), List.of(), Optional.empty(), List.of(workplace), Set.of());
        var f = batchStock(Map.of("minecraft:wheat", 60, "minecraft:coal", 40));
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var order = StationSupplyPlanning.prepare(RULES, oven, f.stock(), f.stores(), List.of(), List.of(worker), demand, 5000).orElseThrow();
        assertEquals(workplace.nextOperationBatches(), order.batches(), "an overdue prefix is still the next operation, never skipped");
        assertTrue(order.batches() <= 3, "twenty future loaves must not delay the first two already covered by the early solve");
        assertEquals(order.batches() * 3, order.materials().get("minecraft:wheat"));
        assertEquals(60L, workplace.materials().get("minecraft:wheat"), "the total raw-material programme remains separate");
        assertEquals(60, f.stock().resources().totalQuantity(HOME, "minecraft:wheat"), "forecasting grants no physical effect");
    }
    @Test void splitWarehouseStockCanProvisionAWholeBatchButCannotStartBeforeItsPortReceivesIt() {
        var f = batchStock(Map.of("minecraft:wheat", 2, "minecraft:coal", 4), Map.of("minecraft:wheat", 1));
        var recipe = RULES.production().require(BakeryRecipes.BREAD); var oven = station("oven", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var demand = new OwnedProductionDemand.Result(List.of(new OwnedProductionDemand.Request(recipe, 20, true)), Map.of(), Map.of(), List.of(),
                new SupplyPlanner.Plan(Map.of()), new GoodsProductionPricing.Assessment(Map.of(), Map.of(), List.of()), List.of(), Map.of(),
                Map.of(), List.of(), List.of(), IndependentFoodSupply.EMPTY, Map.of(), List.of(), Optional.empty(),
                List.of(new ProductionWorkplace(oven.station().id(), recipe.id().value(), 20, Map.of("minecraft:wheat", 60L), Map.of("minecraft:coal", 4L))), Set.of());
        var order = StationSupplyPlanning.prepare(RULES, oven, f.stock(), f.stores(), List.of(), List.of(worker), demand, 0).orElseThrow();
        assertEquals(1, order.batches()); assertEquals(Map.of("minecraft:wheat", 3), order.materials());
        assertEquals(3, f.stock().resources().totalQuantity(HOME, "minecraft:wheat"));
        assertTrue(order.readyBatch(recipe, f.stock(), oven.station(), HOME).isEmpty(), "a supply promise is not delivered input");
        var ledger = f.stock().resources(); var inputCustody = oven.station().custody(ActorContainerItemOrder.StationPort.INPUT);
        var input = ContainerResourceAccounts.id(inputCustody);
        for (int i = 0; i < 2; i++) {
            var source = ledger.accounts().get(new SubjectId("custody:batch-" + i));
            var portion = new TreeMap<SubjectId, Integer>();
            for (var entry : source.lotQuantities().entrySet()) if (ledger.lots().get(entry.getKey()).itemKind().equals("minecraft:wheat")) portion.put(entry.getKey(), entry.getValue());
            ledger = i == 0 ? ledger.transferToNewAccount(source.id(), new CustodyAccount(input, inputCustody, portion, Map.of()))
                    : ledger.transfer(source.id(), input, portion, Map.of());
            var presentations = new ArrayList<>(f.stock().sources().containers().values());
            presentations.add(ResourceStockSource.fresh(STOCK, oven.station().containerId()));
            var delivered = ResourceStockState.fresh(STOCK, ledger, f.stock().controllers(), ResourceStockSources.fresh(presentations));
            if (i == 0) {
                assertTrue(order.readyBatch(recipe, delivered, oven.station(), HOME).isEmpty(), "two wheat cannot start a three-wheat recipe");
                var prepared = oven.prepared(order).apply(oven);
                var need = StationDeliveryNeeds.read(RULES, prepared, delivered, f.stores(), List.of(), FLOOR, 1000, 0).stream()
                        .filter(value -> value.payload() instanceof CargoDeliveryNeed.Material material && material.kind().equals("minecraft:wheat")).findFirst().orElseThrow();
                assertEquals(1, ((CargoDeliveryNeed.Material) need.payload()).quantity(), "the remaining exact trip must request only the missing unit");
            } else assertEquals(1, order.readyBatch(recipe, delivered, oven.station(), HOME).orElseThrow().batches());
            assertEquals(0, ledger.totalQuantity(HOME, FoodCatalog.BREAD), "delivery itself cannot create output");
        }
        f = batchStock(Map.of("minecraft:wheat", 8, "minecraft:coal", 4));
        assertEquals(2, OwnedProductionDemand.executableBatches(RULES, f.stock(), f.stores(), oven, recipe, 20, 1000, 0));
    }
    @Test void initialFuelDeliveryCoversWholeBatchInsteadOfOnlyFirstProduct() {
        var f = batchStock(Map.of("minecraft:wheat", 64, "minecraft:coal", 32));
        var recipe = RULES.production().require(BakeryRecipes.BREAD); var oven = station("oven", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        int batches = OwnedProductionDemand.executableBatches(RULES, f.stock(), f.stores(), oven, recipe, 100, 1000, 0);
        assertEquals(21, batches);
        var delivery = ProductionFuelPolicy.nextDelivery(RULES.production(), RULES.workCatalog(), recipe, oven.machine(), oven.station(),
                f.stock().resources(), HOME, f.stores(), batches, 1000, 0).orElseThrow();
        long required = Math.multiplyExact(ProductionFuelPolicy.remainingBurnTicks(RULES.workCatalog(), recipe, oven.machine(), 1000, 0), batches);
        long burn = RULES.production().requireFuel(delivery.item()).burnTicks();
        assertTrue(delivery.quantity() * burn >= required);
        assertTrue((delivery.quantity() - 1) * burn < required, "whole-batch provision is the minimum backed fuel");
        assertEquals(63, batches * recipe.inputUnitsPerBatch());
        assertEquals(21, recipe.outputForInput(63));
    }
    @Test void foodFuelDeliveryRetainsOnlyAnUnallocatedIngredientBackedNextLoad() {
        var f = batchStock(Map.of("minecraft:wheat", 64, "minecraft:coal", 32));
        var oven = station("oven", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var recipe = RULES.production().require(BakeryRecipes.BREAD);
        oven = oven.prepared(new StationSupplyOrder(oven.owner(), 1, recipe.id(), 1, Map.of("minecraft:wheat", 3), Optional.empty(), new SubjectId("lot:next-food"))).apply(oven);
        var food = new HouseholdFoodDemand.Demand(100, 100, 300, 300, io.farfrontier.palemirror.frontier.v3.model.supply.SupplyReservePlanner.Rate.ZERO, 0);
        long floor = HouseholdFuelDemand.nextLoadBurnTicks(RULES, food, f.stock(), List.of(oven), oven, f.stores(), 1000);
        var ordinary = StationDeliveryNeeds.read(RULES, oven, f.stock(), f.stores(), List.of(), FLOOR, 1000, 0);
        var buffered = StationDeliveryNeeds.read(RULES, oven, f.stock(), f.stores(), List.of(), FLOOR, 1000, 0, floor);
        int before = fuelQuantity(ordinary), after = fuelQuantity(buffered);
        assertTrue(after > before, "the ordinary recipe request covers one load only; the food owner must stage its actual backed successor");
        assertTrue(after * RULES.production().requireFuel("minecraft:coal").burnTicks() >= floor);
        assertEquals(64, f.stock().resources().totalQuantity(HOME, "minecraft:wheat"), "advice must not consume or reserve ingredients");
        var other = station("another_oven", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        assertEquals(floor, HouseholdFuelDemand.nextLoadBurnTicks(RULES, food, f.stock(), List.of(oven, other), oven, f.stores(), 1000), "an idle oven cannot hide the active oven's backed successor");
        other = other.prepared(new StationSupplyOrder(other.owner(), 1, recipe.id(), 21, Map.of("minecraft:wheat", 63), Optional.empty(), new SubjectId("lot:other-food"))).apply(other);
        var covered = new HouseholdFoodDemand.Demand(22, 22, 66, 66, io.farfrontier.palemirror.frontier.v3.model.supply.SupplyReservePlanner.Rate.ZERO, 0);
        assertEquals(0, HouseholdFuelDemand.nextLoadBurnTicks(RULES, covered, f.stock(), List.of(oven, other), other, f.stores(), 1000), "a fulfilled target cannot create another next-load obligation");
        var competing = station("z_oven", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        competing = competing.prepared(new StationSupplyOrder(competing.owner(), 1, recipe.id(), 21, Map.of("minecraft:wheat", 63), Optional.empty(), new SubjectId("lot:competing-food"))).apply(competing);
        assertEquals(0, HouseholdFuelDemand.nextLoadBurnTicks(RULES, food, f.stock(), List.of(competing, other), other, f.stores(), 1000), "another admitted order owns its material backing first");
        assertEquals(0, HouseholdFuelDemand.nextLoadBurnTicks(RULES, food, f.stock(), List.of(oven), oven, List.of(), 1000), "no admissible warehouse backing means no buffer");
    }
    @Test void parallelOvensRetainTheirOwnDeliveredSuccessorAndShareTheWarehouseOnlyOnce() {
        var recipe = RULES.production().require(BakeryRecipes.BREAD);
        var food = new HouseholdFoodDemand.Demand(100, 100, 300, 300, SupplyReservePlanner.Rate.ZERO, 0);
        var first = station("a_oven", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var second = station("z_oven", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var spec = second.station();
        var adjacent = new ProductionStationSpec(spec.id(), first.station().facilityId(), spec.containerId(),
                spec.equipmentType(), spec.capability(), spec.workplaceId(), spec.workerStation().offset(4, 0, 0),
                spec.socketSurface().offset(4, 0, 0), spec.facing(), spec.inputSlots(), spec.outputSlot(),
                spec.fuelSlot(), spec.maintenanceSlot());
        var registration = ((ProductionOutputAuthority.Independent) first.machine().outputAuthority()).world();
        second = ProductionStationOwnerState.fresh(registration, HOME, adjacent);
        first = first.prepared(new StationSupplyOrder(first.owner(), 1, recipe.id(), 1, Map.of("minecraft:wheat", 3), Optional.empty(), new SubjectId("lot:first"))).apply(first);
        second = second.prepared(new StationSupplyOrder(second.owner(), 1, recipe.id(), 1, Map.of("minecraft:wheat", 3), Optional.empty(), new SubjectId("lot:second"))).apply(second);
        var f = batchStock(Map.of("minecraft:wheat", 129));
        assertEquals(21, HouseholdFoodBuffer.nextBatches(RULES, food, f.stock(), List.of(second, first), first, f.stores()));
        assertEquals(20, HouseholdFoodBuffer.nextBatches(RULES, food, f.stock(), List.of(first, second), second, f.stores()),
                "123 wheat left after both current orders back 41 distinct successor loaves");
        f = batchStock(Map.of("minecraft:wheat", 12));
        var source = f.stock().resources().accounts().get(new SubjectId("custody:batch-0"));
        var lot = source.lotQuantities().keySet().iterator().next();
        var custody = second.station().custody(ActorContainerItemOrder.StationPort.INPUT);
        var ledger = f.stock().resources().transferToNewAccount(source.id(), new CustodyAccount(ContainerResourceAccounts.id(custody), custody, Map.of(lot, 9), Map.of()));
        var stock = OwnedStockFixtures.fresh(STOCK, ledger, f.stock().controllers());
        assertEquals(0, HouseholdFoodBuffer.nextBatches(RULES, food, stock, List.of(first, second), first, f.stores()));
        assertEquals(2, HouseholdFoodBuffer.nextBatches(RULES, food, stock, List.of(first, second), second, f.stores()),
                "six wheat already at the later oven must retain their own heat backing");
        assertEquals(640, HouseholdFuelDemand.nextLoadBurnTicks(RULES, food, stock, List.of(second, first), second, f.stores(), 1000));
        assertEquals(12, stock.resources().totalQuantity(HOME, "minecraft:wheat"), "advice cannot spend or duplicate grain");
        var admittedOrder = second.supply().orElseThrow();
        var step = new SettlementProductionPlan.Step(admittedOrder.output(), second.owner(), recipe.id(), SettlementProductionPlan.Phase.SUPPLY,
                second.station().custody(ActorContainerItemOrder.StationPort.INPUT), Optional.empty(), admittedOrder.materials(),
                Optional.of(admittedOrder), Map.of(), Optional.empty(), 0, 0, Map.of());
        var economy = guardEconomy(0);
        var live = new SettlementProductionPlan(economy.owner(), 1, Set.of(), Set.of("minecraft:wheat"), List.of(step), Map.of(), List.of(),
                new SupplyPlanner.Plan(Map.of()), Map.of(), List.of(new SettlementProductionPlan.Allocation(admittedOrder.output(), true, Map.of(), Map.of())));
        var withdrawn = stock.apply(new ResourceAllocationChanged(STOCK,
                new OwnerOperationId(economy.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, live.sequence()), live));
        assertEquals(0, HouseholdFoodBuffer.nextBatches(RULES, food, withdrawn, List.of(first, second), first, f.stores()));
        assertEquals(3, HouseholdFoodBuffer.nextBatches(RULES, food, withdrawn, List.of(first, second), second, f.stores()),
                "the superseded first order cannot still reserve the shared three wheat");
    }
    @Test void nextGrainLoadOverlapsBakingWithoutCountingItsCurrentIngredientsTwice() {
        var recipe = RULES.production().require(BakeryRecipes.BREAD);
        var food = new HouseholdFoodDemand.Demand(100, 100, 300, 300, io.farfrontier.palemirror.frontier.v3.model.supply.SupplyReservePlanner.Rate.ZERO, 0);
        for (int[] example : List.of(new int[]{3, 3, 0, 0}, new int[]{9, 3, 2, 6}, new int[]{9, 6, 2, 3}, new int[]{6, 6, 1, 0}, new int[]{126, 63, 21, 63, 63})) {
            var f = batchStock(Map.of("minecraft:wheat", example[0]));
            var oven = station("oven", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
            var source = f.stock().resources().accounts().get(new SubjectId("custody:batch-0")); var lot = source.lotQuantities().keySet().iterator().next();
            var custody = oven.station().custody(ActorContainerItemOrder.StationPort.INPUT); var input = ContainerResourceAccounts.id(custody);
            var ledger = f.stock().resources().transferToNewAccount(source.id(), new CustodyAccount(input, custody, Map.of(lot, example[1]), Map.of()));
            var stock = OwnedStockFixtures.fresh(STOCK, ledger, f.stock().controllers());
            var actor = new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, new SubjectId("resident:baker"));
            var acquire = new ResidentAuthorityChange.Acquire(actor, new OwnerOperationId(HOUSE, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                    new ResidentAuthorityChange.Activity(ActorActivityKind.PRODUCTION, new SubjectId("work:baking"), io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                    ResidentAuthorityChange.Admission.VACANT, Optional.empty());
            var grant = ResidentAuthorityState.vacant(actor, Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION))).opened(acquire).completed().current().orElseThrow();
            int current = example.length == 5 ? example[4] : 3;
            var operation = new ProductionOperation(new ProductionOperation.Id(new SubjectId("operation:current")), oven.station().id(), new SubjectId("work:baking"),
                    recipe.id(), new ProductionOperation.FungibleInput(input, Map.of(lot, current), Map.of()), new SubjectId("lot:current-bread"), current, current / 3,
                    Optional.of(WorkProgress.pending(320L * (current / 3), 0)), false, new ProductionOperation.SettlementInitiator(HOME), Optional.empty());
            oven = new ProductionStationOwnerState(oven.owner(), HOME, oven.station(), 1, oven.machine().start(operation), Optional.of(grant), Optional.empty(), 0);
            int batches = HouseholdFoodBuffer.nextBatches(RULES, food, stock, List.of(oven), oven, f.stores());
            assertEquals(example[2], batches);
            if (current == 63) {
                var spec = oven.station();
                var oneSlot = new ProductionStationSpec(spec.id(), spec.facilityId(), spec.containerId(), spec.equipmentType(), spec.capability(), spec.workplaceId(),
                        spec.workerStation(), spec.socketSurface(), spec.facing(), List.of(0), 1, OptionalInt.of(2), OptionalInt.of(3));
                var compact = new ProductionStationOwnerState(oven.owner(), HOME, oneSlot, oven.revision(), oven.machine(), oven.worker(), oven.pending(), oven.nextReviewTick());
                assertEquals(0, HouseholdFoodBuffer.nextBatches(RULES, food, stock, List.of(compact), compact, f.stores()),
                        "one INPUT slot cannot stage a second load while the current 63 ingredients are retained");
                assertEquals(21L * 320, HouseholdFuelDemand.nextLoadBurnTicks(RULES, food, stock, List.of(oven), oven, f.stores(), 1000),
                        "the real warehouse-backed successor needs heat even while current ingredients remain in INPUT");
                assertEquals(0, HouseholdFuelDemand.nextLoadBurnTicks(RULES, food, stock, List.of(oven), oven, List.of(), 1000),
                        "the current ingredients alone never back another load");
            }
            if (example[0] == 6) {
                var other = station("z_competing", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
                other = other.prepared(new StationSupplyOrder(other.owner(), 1, recipe.id(), 1, Map.of("minecraft:wheat", 3), Optional.empty(), new SubjectId("lot:other"))).apply(other);
                assertEquals(1, HouseholdFoodBuffer.nextBatches(RULES, food, stock, List.of(oven, other), oven, f.stores()));
                assertEquals(1, HouseholdFoodBuffer.nextBatches(RULES, food, stock, List.of(other, oven), oven, f.stores()),
                        "another order cannot allocate grain already delivered to this INPUT");
            }
            var needs = StationDeliveryNeeds.read(RULES, oven, stock, f.stores(), List.of(), FLOOR, 1000, 0, 0,
                    batches == 0 ? Map.of() : Map.of("minecraft:wheat", batches * 3));
            assertEquals(example[3], needs.stream().filter(value -> value.payload() instanceof CargoDeliveryNeed.Material material && material.kind().equals("minecraft:wheat"))
                    .mapToInt(value -> ((CargoDeliveryNeed.Material) value.payload()).quantity()).sum());
            assertEquals(example[0], stock.resources().totalQuantity(HOME, "minecraft:wheat"));
            assertFalse(oven.machine().operation().orElseThrow().transformed(), "buffering cannot produce bread");
            var consumed = OwnedStockFixtures.fresh(STOCK, new FungibleResourceLedger(Map.of(), Map.of(), Map.of(), Map.of()), f.stock().controllers());
            assertEquals(0, HouseholdFoodBuffer.nextBatches(RULES, food, consumed, List.of(oven), oven, f.stores()));
            assertTrue(StationDeliveryNeeds.read(RULES, oven, consumed, f.stores(), List.of(), FLOOR, 1000, 0, 1000,
                    Map.of("minecraft:wheat", 3)).isEmpty(), "stock may publish consumption before the station publishes transformation");
        }
    }
    private static int fuelQuantity(List<CargoDeliveryNeed> needs) {
        return needs.stream().filter(value -> value.route() instanceof CargoDeliveryNeed.Supply supply && supply.receiving() instanceof ShipmentEndpoint.ProductionPort port
                && port.port() == ActorContainerItemOrder.StationPort.FUEL).map(CargoDeliveryNeed::payload).map(CargoDeliveryNeed.Material.class::cast)
                .mapToInt(CargoDeliveryNeed.Material::quantity).sum();
    }
    @Test void batchIsBoundedByActualHeatAndInputCapacityWhileIndividualIdentityStaysSingular() {
        var f = batchStock(Map.of("minecraft:wheat", 64, "minecraft:coal", 1));
        var recipe = RULES.production().require(BakeryRecipes.BREAD); var oven = station("oven", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        long heat = RULES.production().requireFuel("minecraft:coal").burnTicks();
        long perBatch = ProductionFuelPolicy.remainingBurnTicks(RULES.workCatalog(), recipe, oven.machine(), 1000, 0);
        assertEquals(Math.min(21, heat / perBatch), OwnedProductionDemand.executableBatches(RULES, f.stock(), f.stores(), oven, recipe, Long.MAX_VALUE, 1000, 0));
        var tools = batchStock(Map.of("minecraft:cobblestone", 64, "minecraft:stick", 64));
        var hoe = RULES.production().recipes().stream().filter(value -> value.outcome() instanceof ProductionRecipeOutcome.Individual
                && value.product().itemKind().equals("minecraft:stone_hoe")).findFirst().orElseThrow();
        var forge = station("forge", ProductionEquipment.FORGE, ProductionStationSpec.Capability.FABRICATION);
        assertEquals(1, OwnedProductionDemand.executableBatches(RULES, tools.stock(), tools.stores(), forge, hoe, 10, 1000, 0));
    }
    @Test void anUnsecuredCompetingChainCannotHideTheHouseholdsFoodDeadline() {
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var input = batchStock(Map.of("minecraft:wheat", 3, "minecraft:oak_planks", 2));
        long dayWork = RULES.residentLife().workTicks();
        // The same person's whole work window is desired by a chain whose iron
        // has not arrived. Two 300-tick planks back the current 320-work loaf.
        var future = new SupplyPlanner.Process("test:unsecured-arrow-chain", GuardAmmunition.ARROW, 1,
                Map.of("minecraft:raw_iron", 1), 0, Map.of(), 0, dayWork, dayWork, 128, dayWork,
                Map.of(worker.id().value(), dayWork));
        var oven = station("bakery", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var result = OwnedProductionDemand.calculate(new OwnedProductionDemand.Input(RULES, HOME, input.stock(), input.stores(), List.of(), List.of(),
                SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife()), List.of(oven), List.of(worker),
                Map.of(FoodCatalog.BREAD, 2L, GuardAmmunition.ARROW, 128L), List.of(future), 0, new SupplyPlanningWindow(RULES.residentLife().dayTicks())));
        assertTrue(result.requests().stream().anyMatch(value -> value.recipe().id().equals(BakeryRecipes.BREAD) && value.inputsReady()),
                () -> "a known nutritional deadline must reach the shared allocator: " + diagnostic(result));
        assertEquals(3, input.stock().resources().totalQuantity(HOME, "minecraft:wheat"), "planning grants no consumption or output");
        assertTrue(result.supply().require(GuardAmmunition.ARROW).production() == 0, "the missing iron is not invented");
    }
    @Test void cropAdmissionCannotRotateTextileReserveAheadOfAnEarlierFoodDeadline() {
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var input = batchStock(Map.of("minecraft:oak_planks", 1));
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var food = HouseholdFoodDemand.calculate(RULES, List.of(worker), household, input.stock(), 0);
        var production = OwnedProductionDemand.calculate(new OwnedProductionDemand.Input(RULES, HOME, input.stock(), input.stores(), List.of(), List.of(), household,
                List.of(station("bakery", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING),
                        station("spinning", ProductionEquipment.SPINNING, ProductionStationSpec.Capability.SPINNING)), List.of(worker),
                Map.of(FoodCatalog.BREAD, food.breadTarget(), "minecraft:string", 10L), List.of(), 0, new SupplyPlanningWindow(RULES.residentLife().dayTicks())));
        var missing = OwnedCropDemand.read(RULES, food, production.rawShortfalls());
        assertTrue(missing.get(ResourceSiteKind.WHEAT_FIELD) > 0); assertTrue(missing.get(ResourceSiteKind.COTTON_FIELD) > 0);
        var deadlines = OwnedCropDemand.deadlines(RULES, food, production);
        assertTrue(deadlines.get(ResourceSiteKind.WHEAT_FIELD) < deadlines.get(ResourceSiteKind.COTTON_FIELD));
        var cottonFirst = new ArrayList<>(List.of(ResourceSiteKind.COTTON_FIELD, ResourceSiteKind.WHEAT_FIELD));
        cottonFirst.sort(OwnedCropDemand.priority(missing, deadlines));
        assertEquals(ResourceSiteKind.WHEAT_FIELD, cottonFirst.getFirst(), "admission rotation must not erase the consumer's shortage deadline");
        var ties = new ArrayList<>(List.of(ResourceSiteKind.COTTON_FIELD, ResourceSiteKind.WHEAT_FIELD));
        ties.sort(OwnedCropDemand.priority(missing, Map.of(ResourceSiteKind.WHEAT_FIELD, 20L, ResourceSiteKind.COTTON_FIELD, 20L)));
        assertEquals(ResourceSiteKind.COTTON_FIELD, ties.getFirst(), "equal urgency preserves existing crop fairness");
        assertEquals(0, input.stock().resources().totalQuantity(HOME, FoodCatalog.BREAD), "priority grants neither food nor an artificial harvest");
    }
    private static String diagnostic(OwnedProductionDemand.Result result) {
        return result.requests().stream().map(value -> value.recipe().id().value() + "=" + value.batches() + "/ready:" + value.inputsReady()).toList()
                + "; raw=" + result.rawShortfalls() + "; blocked=" + result.blocked() + "; deficits=" + result.toolDeficits();
    }
    private static OwnedProductionDemand.Result ammunition(BatchStock input, Map<String, Long> additional) {
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var economy = guardEconomy(3);
        var security = GuardRecruitmentState.fresh(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, HOME), RULES);
        var targets = new TreeMap<>(additional); targets.put(GuardAmmunition.ARROW, OwnedGuardAmmunitionDemand.read(RULES, economy, security).target());
        return OwnedProductionDemand.calculate(new OwnedProductionDemand.Input(RULES, HOME, input.stock(), input.stores(), List.of(), List.of(),
                SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife()),
                List.of(station("forge", ProductionEquipment.FORGE, ProductionStationSpec.Capability.FABRICATION),
                        station("spin", ProductionEquipment.SPINNING, ProductionStationSpec.Capability.SPINNING),
                        station("weave", ProductionEquipment.WEAVING, ProductionStationSpec.Capability.WEAVING)), List.of(worker), targets, List.of(), 0, new SupplyPlanningWindow(RULES.residentLife().dayTicks())));
    }
    @Test void storedAndCarriedMagazineCoverOneReserveAndActualConsumptionReopensManufacturing() {
        var input = batchStock(Map.of(GuardAmmunition.ARROW, 64, "pale_mirror:iron_arrowhead", 4, "minecraft:stick", 4, "pale_mirror:cloth", 1));
        var ledger = input.stock().resources(); var source = new SubjectId("custody:batch-0"); var pocket = new SubjectId("custody:archer");
        var lot = ledger.lots().values().stream().filter(value -> value.itemKind().equals(GuardAmmunition.ARROW)).findFirst().orElseThrow().id();
        var accounts = new HashMap<>(ledger.accounts()); var stored = new TreeMap<>(accounts.get(source).lotQuantities()); stored.put(lot, 32);
        accounts.put(source, accounts.get(source).withQuantities(stored, Map.of()));
        accounts.put(pocket, new CustodyAccount(pocket, new ResourceCustody.Actor(BOOTSTRAP.settlements().getFirst().residents().getFirst().id()), Map.of(lot, 32), Map.of()));
        ledger = new FungibleResourceLedger(ledger.lots(), ledger.claims(), accounts, Map.of());
        var carried = new BatchStock(OwnedStockFixtures.fresh(STOCK, ledger, Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION))), input.stores());
        assertTrue(ammunition(carried, Map.of()).requests().isEmpty(), "32 stored plus 32 carried must cover 64 once, without demanding another magazine");
        ledger = ledger.destroy(pocket, Map.of(lot, 32), Map.of());
        var spent = new BatchStock(OwnedStockFixtures.fresh(STOCK, ledger, Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION))), input.stores());
        var demand = ammunition(spent, Map.of());
        var replacement = demand.requests().stream().filter(value -> value.recipe().product().itemKind().equals(GuardAmmunition.ARROW)).findFirst().orElseThrow();
        assertEquals(4, replacement.batches() * replacement.recipe().product().quantity(), "one available cloth backs four arrows; the missing reserve is not another work grant");
        assertEquals(28, demand.supply().require(GuardAmmunition.ARROW).purchase(), "the rest of the missing magazine remains an economic need");
        assertTrue(replacement.inputsReady());
        assertEquals(32, spent.stock().resources().totalQuantity(HOME, GuardAmmunition.ARROW), "planning cannot create its proposed output");
        assertTrue(ammunition(carried, Map.of()).requests().isEmpty(), "a new observation cannot mutate the retained input");
    }
    @Test void ammunitionAndClinicalDemandKeepTheSharedTextileDependencyAndFiniteClothBudget() {
        var input = batchStock(Map.of(GuardAmmunition.ARROW, 32, "pale_mirror:iron_arrowhead", 4, "minecraft:stick", 4, "pale_mirror:cloth", 1));
        var demand = ammunition(input, Map.of(RULES.clinical().bandage(), 4L));
        assertTrue(demand.rawShortfalls().getOrDefault("pale_mirror:cotton", 0L) > 0, () -> diagnostic(demand));
        long backed = demand.supply().backedRecipes().entrySet().stream().filter(entry -> entry.getKey().equals("pale_mirror:cloth_arrows")
                || entry.getKey().equals("pale_mirror:bandages")).mapToLong(Map.Entry::getValue).sum();
        assertTrue(backed <= 1, "one cloth cannot back both arrow fletching and bandages");
        assertEquals(1, input.stock().resources().totalQuantity(HOME, "pale_mirror:cloth"));
    }
    @Test void realSpruceAndOreSelectTheirUpstreamRecipesWithoutInventingOakOrReadyTools() {
        var ironWork = new EquipmentDemand("field", List.of(new ToolRequirement(ToolAbilities.TILL, 2, 1)), 1, 1, 10);
        var result = demand(Map.of("minecraft:spruce_log", 1, "minecraft:raw_iron", 2, "minecraft:coal", 4), new ResourceCustody.Container(STORE), ironWork, false);
        assertTrue(result.requests().stream().anyMatch(request -> request.recipe().product().itemKind().equals("minecraft:spruce_planks") && request.inputsReady()), () -> diagnostic(result));
        assertTrue(result.requests().stream().anyMatch(request -> request.recipe().product().itemKind().equals("minecraft:iron_ingot") && request.inputsReady()));
        assertTrue(result.requests().stream().anyMatch(request -> request.recipe().product().itemKind().equals("minecraft:iron_hoe") && !request.inputsReady()));
        assertFalse(result.requests().stream().anyMatch(request -> request.recipe().product().itemKind().equals("minecraft:oak_planks")));
        assertTrue(result.rawShortfalls().isEmpty());
    }
    @Test void carriedIntermediatesCoverDemandButCannotBackAReadyRecipe() {
        var ironWork = new EquipmentDemand("field", List.of(new ToolRequirement(ToolAbilities.TILL, 2, 1)), 1, 1, 10);
        var result = demand(Map.of("minecraft:spruce_planks", 4, "minecraft:iron_ingot", 2, "minecraft:coal", 4), new ResourceCustody.Actor(BOOTSTRAP.settlements().getFirst().residents().getFirst().id()), ironWork, false);
        assertFalse(result.requests().stream().anyMatch(request -> request.recipe().product().itemKind().endsWith("_planks")), () -> diagnostic(result));
        assertTrue(result.requests().stream().noneMatch(OwnedProductionDemand.Request::inputsReady), "a carrier is not a withdrawable warehouse");
        assertTrue(result.rawShortfalls().isEmpty());
    }
    @Test void lostWorkingEquipmentCanUseAPresentNoncombustionAlternativeInsteadOfWaitingForItsOwnFuel() {
        var need = new EquipmentDemand("mining:dig", List.of(new ToolRequirement(ToolAbilities.DIG, 0, 1)), 1, 4, 200);
        var result = demand(Map.of("minecraft:cobblestone", 4, "minecraft:iron_ingot", 12, "minecraft:stick", 16),
                new ResourceCustody.Container(STORE), need, true);
        assertTrue(result.requests().stream().anyMatch(request -> request.recipe().product().itemKind().equals("minecraft:stone_shovel") && request.inputsReady()),
                () -> "restore a missing working unit with actual present materials; a coal prospect cannot fuel its own supplier: " + diagnostic(result));
        assertFalse(result.requests().stream().anyMatch(request -> request.recipe().product().itemKind().equals("minecraft:iron_shovel")));
    }
    @Test void anUnfundedToolOrderCannotCoverFieldDemandOrOccupyTheOnlyForge() {
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var forge = station("field_forge", ProductionEquipment.FORGE, ProductionStationSpec.Capability.FABRICATION);
        var stranded = new StationSupplyOrder(forge.owner(), 1, new ProductionRecipe.Id("pale_mirror:make_wooden_hoe_acacia"), 1,
                Map.of("minecraft:acacia_planks", 2, "minecraft:stick", 2), Optional.empty(), new SubjectId("lot:stranded-hoe"));
        var waiting = forge.prepared(stranded).apply(forge);
        var available = batchStock(Map.of("minecraft:oak_planks", 8, "minecraft:stick", 16));
        var need = new EquipmentDemand("field", List.of(new ToolRequirement(ToolAbilities.TILL, 0, 1)), 1, 1, 10);
        var economy = guardEconomy(0);
        var demand = OwnedProductionDemand.calculate(new OwnedProductionDemand.Input(RULES, HOME, available.stock(), available.stores(),
                List.of(need), List.of(), household, List.of(waiting), List.of(worker), Map.of(), List.of(), 1,
                new SupplyPlanningWindow(RULES.residentLife().dayTicks())));
        assertTrue(demand.chain().stream().anyMatch(process -> process.process().equals("pale_mirror:make_wooden_hoe_oak")),
                () -> "deficits=" + demand.toolDeficits() + " targets=" + demand.targets() + " chain=" + demand.chain());
        var next = SettlementProductionPlanning.choose(RULES, economy, available.stock(), available.stores(), List.of(), List.of(worker),
                household, List.of(waiting), List.of(), demand, 1);
        var admitted = available.stock().apply(new ResourceAllocationChanged(STOCK,
                new OwnerOperationId(economy.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, next.sequence()), next));
        assertTrue(waiting.withdrawUnbacked(admitted.allocations()).isPresent());
    }
    @Test void consecutiveFieldToolsShareIngredientTripsButOnlyOneToolIsPromised() {
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var forge = station("tool_series", ProductionEquipment.FORGE, ProductionStationSpec.Capability.FABRICATION);
        var materials = batchStock(Map.of("minecraft:oak_planks", 8, "minecraft:stick", 8));
        var field = new EquipmentDemand("field", List.of(new ToolRequirement(ToolAbilities.TILL, 0, 1)), 4, 4, 1);
        var demand = OwnedProductionDemand.calculate(new OwnedProductionDemand.Input(RULES, HOME, materials.stock(), materials.stores(),
                List.of(field), List.of(), household, List.of(forge), List.of(worker), Map.of(), List.of(), 1,
                new SupplyPlanningWindow(RULES.residentLife().dayTicks())));
        var economy = guardEconomy(0);
        var plan = SettlementProductionPlanning.choose(RULES, economy, materials.stock(), materials.stores(), List.of(), List.of(worker),
                household, List.of(forge), List.of(), demand, 1);
        var order = plan.step(forge.owner()).flatMap(SettlementProductionPlan.Step::preparation).orElseThrow();
        assertEquals(1, order.batches());
        var admitted = materials.stock().apply(new ResourceAllocationChanged(STOCK,
                new OwnerOperationId(economy.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, plan.sequence()), plan));
        var deliveries = StationDeliveryNeeds.read(RULES, forge.prepared(order).apply(forge), admitted,
                materials.stores(), List.of(), FLOOR, 1000, 1, 0, Map.of(), List.of(), List.of());
        for (String item : List.of("minecraft:oak_planks", "minecraft:stick"))
            assertTrue(deliveries.stream().anyMatch(need -> need.payload() instanceof CargoDeliveryNeed.Material material
                    && material.kind().equals(item) && material.quantity() == 8), () -> deliveries.toString());
    }
    @ParameterizedTest @CsvSource({"true,true", "false,true", "true,false"})
    void aSelectedToolPredecessorCanUseTheSharedWoodshopBeforeAnotherFuelBatch(boolean oakAvailable, boolean supportsFood) {
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var mill = station("restoration_mill", ProductionEquipment.WOODWORKING, ProductionStationSpec.Capability.WOODWORKING);
        var forge = station("restoration_forge", ProductionEquipment.FORGE, ProductionStationSpec.Capability.FABRICATION);
        var oven = station("restoration_oven", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var quantities = new TreeMap<>(Map.of("minecraft:birch_log", 5, "minecraft:cobblestone", 3,
                "minecraft:stick", 1, "minecraft:wheat", 12));
        if (oakAvailable) quantities.put("minecraft:oak_log", 1);
        var held = batchStock(quantities);
        var processes = List.of(
                new ProductionChainAllocation.PlannedProcess("pale_mirror:birch_planks",
                        "minecraft:birch_planks", 2, Map.of("minecraft:birch_log", 2L), Map.of()),
                new ProductionChainAllocation.PlannedProcess("pale_mirror:oak_planks",
                        "minecraft:oak_planks", 1, Map.of("minecraft:oak_log", 1L), Map.of()),
                new ProductionChainAllocation.PlannedProcess("pale_mirror:sticks",
                        "minecraft:stick", 1, Map.of("minecraft:oak_planks", 2L), Map.of()),
                new ProductionChainAllocation.PlannedProcess("pale_mirror:make_stone_hoe",
                        "minecraft:stone_hoe", 1, Map.of("minecraft:stick", 2L, "minecraft:cobblestone", 2L), Map.of()),
                new ProductionChainAllocation.PlannedProcess(BakeryRecipes.BREAD.value(),
                        FoodCatalog.BREAD, 4, Map.of("minecraft:wheat", 12L), Map.of("minecraft:birch_planks", 4L)));
        var workplaces = processes.stream().map(process -> new ProductionWorkplace(
                process.product().equals("minecraft:stone_hoe") ? forge.station().id()
                        : process.product().equals(FoodCatalog.BREAD) ? oven.station().id() : mill.station().id(),
                process.process(), process.batches(), process.inputs(), process.fuels())).toList();
        var requests = processes.stream().map(process -> new OwnedProductionDemand.Request(
                RULES.production().require(new ProductionRecipe.Id(process.process())), process.batches(), true)).toList();
        var foodNeed = new SupplyPlanner.Demand(0, 4, 0, 0, Set.of(SupplyPlanner.Reason.CONSUMPTION_DEADLINE), Optional.of(BakeryRecipes.BREAD.value()));
        var shortfalls = new HashMap<>(Map.of(FoodCatalog.BREAD, foodNeed));
        if (!supportsFood) shortfalls.put("minecraft:cotton", new SupplyPlanner.Demand(0, 1, 0, 1000,
                Set.of(SupplyPlanner.Reason.CONSUMPTION_DEADLINE), Optional.empty()));
        var demand = new OwnedProductionDemand.Result(requests, Map.of(), Map.of(), List.of(), new SupplyPlanner.Plan(shortfalls),
                new GoodsProductionPricing.Assessment(Map.of(), Map.of(), List.of()), processes, Map.of(FoodCatalog.BREAD, 4L),
                Map.of("minecraft:stone_hoe", Set.of(supportsFood ? FoodCatalog.BREAD : "minecraft:cotton")), List.of(), List.of(), IndependentFoodSupply.EMPTY,
                Map.of(), List.of(), Optional.empty(), workplaces, Set.of());
        var plan = SettlementProductionPlanning.choose(RULES, guardEconomy(0), held.stock(), held.stores(), List.of(), List.of(worker), household,
                List.of(mill, forge, oven), List.of(), demand, 0);
        var preparation = plan.step(mill.owner()).flatMap(SettlementProductionPlan.Step::preparation).orElseThrow();
        assertEquals(oakAvailable && supportsFood ? "pale_mirror:oak_planks" : "pale_mirror:birch_planks", preparation.recipe().value());
        assertTrue(plan.step(forge.owner()).isEmpty(), "one available stick cannot start the selected hoe");
    }

    @ParameterizedTest @CsvSource({"true,false", "true,true", "false,false"})
    void anAdmittedBakeryCanStageItsSelectedFuelBeforeTheNextGrainLoad(boolean fuelPresent, boolean competingIngredient) {
        var people = BOOTSTRAP.settlements().getFirst().residents().stream().limit(15)
                .map(resident -> HumanPopulation.initialProfile(BOOTSTRAP, resident, 0)).toList();
        var household = SettlementActivityState.fresh(HOUSE, people.stream().map(ResidentProfile::id).toList(), RULES.residentLife());
        var oven = station("future_grain_oven", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var mill = station("future_grain_mill", ProductionEquipment.WOODWORKING, ProductionStationSpec.Capability.WOODWORKING);
        String wheat = "minecraft:wheat", planks = "minecraft:oak_planks";
        var held = batchStock(fuelPresent ? Map.of(wheat, 3, planks, 20) : Map.of(wheat, 3));
        var bread = RULES.production().require(BakeryRecipes.BREAD);
        var programmes = new ArrayList<>(List.of(new ProductionChainAllocation.PlannedProcess("field:selected-future-grain", wheat, 57, Map.of(), Map.of()),
                new ProductionChainAllocation.PlannedProcess(bread.id().value(), FoodCatalog.BREAD, 20, Map.of(wheat, 60L), Map.of(planks, 20L))));
        var workplaces = new ArrayList<>(List.of(new ProductionWorkplace(oven.station().id(), bread.id().value(), 20,
                Map.of(wheat, 60L), Map.of(planks, 20L), List.of(), 1, Optional.empty())));
        var requests = new ArrayList<>(List.of(new OwnedProductionDemand.Request(bread, 20, true)));
        if (competingIngredient) {
            var sticks = RULES.production().require(new ProductionRecipe.Id("pale_mirror:sticks"));
            programmes.add(new ProductionChainAllocation.PlannedProcess(sticks.id().value(), "minecraft:stick", 1, Map.of(planks, 2L), Map.of()));
            workplaces.add(new ProductionWorkplace(mill.station().id(), sticks.id().value(), 1, Map.of(planks, 2L), Map.of()));
            requests.add(new OwnedProductionDemand.Request(sticks, 1, true));
        }
        var demand = new OwnedProductionDemand.Result(requests, Map.of(), Map.of(), List.of(), new SupplyPlanner.Plan(Map.of()),
                new GoodsProductionPricing.Assessment(Map.of(), Map.of(), List.of()), programmes, Map.of(FoodCatalog.BREAD, 20L),
                Map.of(), List.of(), List.of(), IndependentFoodSupply.EMPTY, Map.of(), List.of(), Optional.empty(), workplaces, Set.of());
        var economy = guardEconomy(0);
        var plan = SettlementProductionPlanning.choose(RULES, economy, held.stock(), held.stores(), List.of(), people, household,
                List.of(oven, mill), List.of(), demand, 0);
        if (!fuelPresent) {
            assertTrue(plan.step(oven.owner()).isEmpty(), "forecast fuel alone cannot fund the first operation");
            return;
        }
        var order = plan.step(oven.owner()).flatMap(SettlementProductionPlan.Step::preparation).orElseThrow();
        assertEquals(1, order.batches(), "the future grain must not fund another admitted batch");
        var admitted = held.stock().apply(new ResourceAllocationChanged(STOCK,
                new OwnerOperationId(economy.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, plan.sequence()), plan));
        assertTrue(admitted.allocations().acceptsPreparation(order));
        var fuel = admitted.allocations().remaining().entrySet().stream().filter(entry -> entry.getKey().producer().equals(oven.owner())
                && entry.getKey().destination().section().equals(ContainerSectionId.FUEL)).mapToLong(Map.Entry::getValue).sum();
        if (competingIngredient) {
            assertTrue(fuel <= 2, "an enlarged fuel trip cannot consume a selected competing ingredient");
            assertTrue(plan.step(mill.owner()).flatMap(SettlementProductionPlan.Step::preparation).isPresent());
        } else {
            assertEquals(20, fuel, "one bounded delivery can stage the actual fuel of the dated programme");
            var deliveries = StationDeliveryNeeds.read(RULES, oven.prepared(order).apply(oven), admitted, held.stores(), List.of(),
                    FLOOR, 1000, 0, 0, Map.of(), List.of(), List.of());
            assertTrue(deliveries.stream().anyMatch(need -> need.payload() instanceof CargoDeliveryNeed.Material material
                    && material.kind().equals(planks) && material.quantity() == 20), () -> deliveries.toString());
        }
        assertEquals(3, admitted.resources().totalQuantity(HOME, wheat));
        assertEquals(0, admitted.resources().totalQuantity(HOME, FoodCatalog.BREAD));
    }
    @Test void fieldReplenishmentValuesTheTimeUsingTheToolAsWellAsMakingIt() {
        var stores = new ResourceCustody.Container(STORE);
        var till = List.of(new ToolRequirement(ToolAbilities.TILL, 0, 1));
        var need = new EquipmentDemand("field", till, 4, 40, 4000);
        var supply = demand(Map.of("minecraft:oak_planks", 64, "minecraft:cobblestone", 2, "minecraft:stick", 32), stores, need, true);
        assertEquals(1L, supply.targets().get("minecraft:stone_hoe"), () -> supply.targets().toString());
        assertEquals(3L, supply.targets().get("minecraft:wooden_hoe"), () -> supply.targets().toString());
    }
    @Test void movingIngredientsOrFuelIntoTheirStationPreservesExecutableBread() {
        assertEquals(3, assignedBread(9, 0, false));
        assertEquals(3, assignedBread(3, 6, false));
        assertEquals(3, assignedBread(0, 9, false));
        assertEquals(3, assignedBread(9, 0, true));
        assertEquals(1, assignedBread(0, 9, false, true, 1), "two stocked bakeries must not each receive the same one-bread demand");
    }
    private static int assignedBread(int warehouseWheat, int inputWheat, boolean fuelInPort) {
        return assignedBread(warehouseWheat, inputWheat, fuelInPort, false, 3);
    }
    private static int assignedBread(int warehouseWheat, int inputWheat, boolean fuelInPort, boolean twoBakeries, int wanted) {
        return assignBread(warehouseWheat, inputWheat, fuelInPort, twoBakeries ? inputWheat : 0, twoBakeries, wanted).steps().stream()
                .flatMap(step -> step.preparation().stream()).filter(order -> order.recipe().equals(BakeryRecipes.BREAD))
                .mapToInt(StationSupplyOrder::batches).sum();
    }
    @Test void limitedBreadDemandUsesTheCloserToReadyStation() {
        var plan = assignBread(3, 0, false, 3, true, 1);
        var station = station("bakery2", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var first = plan.steps().getFirst();
        assertEquals(station.owner(), first.producer(), "the existing grain should back the first batch");
        assertEquals(1, first.preparation().orElseThrow().batches());
    }
    private static SettlementProductionPlan assignBread(int warehouseWheat, int inputWheat, boolean fuelInPort, int secondInputWheat, boolean twoBakeries, int wanted) {
        var oven = station("bakery", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var second = station("bakery2", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var bakeries = twoBakeries ? List.of(oven, second) : List.of(oven);
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var lots = new TreeMap<SubjectId, ResourceLot>(); var accounts = new TreeMap<SubjectId, CustodyAccount>();
        var groups = new LinkedHashMap<ResourceCustody.Container, Map<String, Integer>>();
        var stored = new HashMap<String, Integer>();
        if (warehouseWheat > 0) stored.put("minecraft:wheat", warehouseWheat);
        if (!fuelInPort) stored.put("minecraft:coal", 4);
        if (!stored.isEmpty()) groups.put(new ResourceCustody.Container(STORE), stored);
        if (inputWheat > 0) groups.put(oven.station().custody(ActorContainerItemOrder.StationPort.INPUT), Map.of("minecraft:wheat", inputWheat));
        if (twoBakeries && secondInputWheat > 0)
            groups.put(second.station().custody(ActorContainerItemOrder.StationPort.INPUT), Map.of("minecraft:wheat", secondInputWheat));
        if (fuelInPort) groups.put(oven.station().custody(ActorContainerItemOrder.StationPort.FUEL), Map.of("minecraft:coal", 4));
        groups.forEach((custody, quantities) -> {
            var bound = new TreeMap<SubjectId, Integer>();
            quantities.forEach((kind, count) -> {
                var id = new SubjectId("lot:split-" + lots.size()); lots.put(id, new ResourceLot(id, HOME, kind, count, "physical-split", List.of())); bound.put(id, count);
            });
            var id = ContainerResourceAccounts.id(custody); accounts.put(id, new CustodyAccount(id, custody, bound, Map.of()));
        });
        var stock = OwnedStockFixtures.fresh(STOCK, new FungibleResourceLedger(lots, Map.of(), accounts, Map.of()), Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION)));
        var store = ContainerRecord.storage(STORE, HOME, 27, StorageBlockKind.BARREL, new ResourceStoragePolicy(
                new ShipmentEndpoint.Storage(HOME, STORE, FLOOR, Optional.empty(), FLOOR), ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE));
        var input = new OwnedProductionDemand.Input(RULES, HOME, stock, List.of(store), List.of(), List.of(), household,
                bakeries, List.of(worker), Map.of(FoodCatalog.BREAD, (long) wanted), List.of(), 0, new SupplyPlanningWindow(RULES.residentLife().dayTicks()));
        var demand = OwnedProductionDemand.calculatePortfolio(input, SourcingMarket.none(), Map.of(),
                OwnedProductionDemand.TimedSupply.EMPTY, List.of(), 0);
        var financial = demand.supply().economy().orElseThrow();
        long saleableWheat = financial.saleableStock().get("minecraft:wheat");
        assertTrue(saleableWheat >= 0 && saleableWheat <= warehouseWheat,
                "station-local grain is not merchandise; genuinely unspent warehouse grain may remain saleable");
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME), ResidentWorkPermissions.none());
        return SettlementProductionPlanning.choose(RULES, economy, stock, List.of(store), List.of(), List.of(worker), household, bakeries, List.of(), demand, 0);
    }

    @Test void coldForgeCanAllocateAnIngotToRestoreForestryBeforeMoreFuelExists() {
        var rules = FrontierRulesets.installed("frontier-v3-natural-twelve-r43");
        String iron = "minecraft:iron_ingot";
        String axeKind = "minecraft:iron_axe";
        var fixture = batchStock(Map.of(iron, 2));
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), rules.residentLife());
        var forge = station("cold_forge", ProductionEquipment.FORGE, ProductionStationSpec.Capability.FABRICATION);
        var axe = new ExactItemStack(new SubjectId("item:spent-axe"), HOME, axeKind, 1,
                new InventoryCustody.ContainerSlot(fixture.stores().getFirst().id(), 0), new ItemCondition(250, 249));
        var tool = ExactEquipmentState.fresh(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.EXACT_CUSTODY, axe.id()),
                axe, Map.of(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.FORESTRY, HOME), Set.of(ActorActivityKind.FORESTRY)));
        var need = new EquipmentDemand("forestry", List.of(rules.forestry().tool()), 1, 12, 160)
                .supporting(Set.of(FoodCatalog.BREAD), ActorActivityKind.FORESTRY);
        var demand = OwnedProductionDemand.calculate(new OwnedProductionDemand.Input(rules, HOME, fixture.stock(), fixture.stores(),
                List.of(need), List.of(tool), household, List.of(forge), List.of(worker), Map.of(FoodCatalog.BREAD, 20L),
                List.of(), 0, new SupplyPlanningWindow(rules.residentLife().dayTicks())));
        var plan = SettlementProductionPlanning.choose(rules, guardEconomy(0), fixture.stock(), fixture.stores(),
                List.of(tool), List.of(worker), household, List.of(forge), List.of(), demand, 0);
        var step = plan.step(forge.owner()).orElseThrow(() -> new AssertionError(diagnostic(demand)));
        var order = step.preparation().orElseThrow();
        assertEquals("pale_mirror:repair_iron_axe", order.recipe().value());
        assertEquals(Optional.of(axe), order.maintenance());
        assertEquals(Map.of(iron, 1), order.materials());
        assertTrue(step.fuelPort().isEmpty());
        assertTrue(rules.production().require(new ProductionRecipe.Id("pale_mirror:make_iron_axe")).requiresCombustion());
    }

    @ParameterizedTest @CsvSource({"249, false, false, false", "243, false, false, false", "243, true, false, false", "243, true, true, false", "243, true, true, true"})
    void aRepairCanBeFundedBeforeTheForesterReturnsTheUsableAxe(int damage, boolean borrowed, boolean hasFuel, boolean ovenWaiting) {
        var rules = FrontierRulesets.installed("frontier-v3-natural-twelve-r43");
        String iron = "minecraft:iron_ingot";
        var f = batchStock(hasFuel ? Map.of("minecraft:wheat", 30, iron, 3, "minecraft:coal", 1)
                : Map.of("minecraft:wheat", 30, iron, 3));
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), rules.residentLife());
        var forge = station("capital_forge", ProductionEquipment.FORGE, ProductionStationSpec.Capability.FABRICATION);
        var oven = station("capital_oven", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var stock = f.stock();
        if (ovenWaiting) {
            var bread = rules.production().require(BakeryRecipes.BREAD);
            var custody = oven.station().custody(ActorContainerItemOrder.StationPort.INPUT);
            var input = ContainerResourceAccounts.id(custody);
            var lot = new ResourceLot(new SubjectId("lot:oven-grain"), HOME, "minecraft:wheat", 3, "test:oven-input", List.of());
            var ledger = stock.resources().issue(lot, new CustodyAccount(input, custody, Map.of(lot.id(), 3), Map.of()));
            stock = OwnedStockFixtures.fresh(STOCK, ledger, stock.controllers());
            var operation = new ProductionOperation(new ProductionOperation.Id(new SubjectId("operation:oven")), oven.station().id(),
                    new SubjectId("work:baking"), bread.id(), new ProductionOperation.FungibleInput(input, Map.of(lot.id(), 3), Map.of()),
                    new SubjectId("lot:oven-bread"), 3, 1, Optional.of(WorkProgress.pending(320, 0)), false,
                    new ProductionOperation.SettlementInitiator(HOME), Optional.empty());
            oven = new ProductionStationOwnerState(oven.owner(), HOME, oven.station(), 1,
                    oven.machine().start(operation), Optional.empty(), Optional.empty(), 0);
        }
        var axe = new ExactItemStack(new SubjectId("item:spent-axe"), HOME, "minecraft:iron_axe", 1,
                new InventoryCustody.ContainerSlot(f.stores().getFirst().id(), 0), new ItemCondition(250, damage));
        var forest = new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.FORESTRY, HOME);
        var tool = ExactEquipmentState.fresh(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.EXACT_CUSTODY, axe.id()), axe,
                Map.of(forest, Set.of(ActorActivityKind.FORESTRY)));
        if (borrowed) {
            var acquire = new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, worker.id()),
                    new OwnerOperationId(forest, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                    new ResidentAuthorityChange.Activity(ActorActivityKind.FORESTRY, new SubjectId("forest-work:renewal"),
                            ActorActivityCapability.Interruption.RETAIN_CONTINUATION), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
            var endpoint = f.stores().getFirst().storage().orElseThrow().endpoint();
            tool = tool.apply(new ExactEquipmentChange.Reserve(tool.owner(), new OwnerOperationId(forest, OwnerOperationId.Kind.EQUIPMENT_RESERVE, 1),
                    tool.revision(), axe, acquire, endpoint));
            tool = new ExactEquipmentState(tool.owner(), axe.withCustody(new InventoryCustody.Actor(worker.id())), tool.revision(),
                    tool.permittedUses(), tool.acceptedSequences(), tool.reservation(), tool.lastAccepted(), tool.transfer(), tool.lastSettled(),
                    tool.meleeUse(), tool.death(), tool.rangedUse(), tool.groundPickup(), tool.playerToss(), tool.groundLoss(),
                    tool.containerMove(), tool.actorDrop(), tool.coldUse(), tool.lastWork());
        }
        var equipment = List.of(tool);
        var need = new EquipmentDemand("food-fuel", List.of(new ToolRequirement(ToolAbilities.CHOP, 2, 4)), 1, 8, 10)
                .supporting(Set.of(FoodCatalog.BREAD), ActorActivityKind.FORESTRY);
        var economy = guardEconomy(0);
        var demand = OwnedProductionDemand.calculate(new OwnedProductionDemand.Input(rules, HOME, stock, f.stores(), List.of(need), equipment, household,
                List.of(forge, oven), List.of(worker), Map.of(FoodCatalog.BREAD, 20L, "pale_mirror:iron_arrowhead", 12L), List.of(), 0,
                new SupplyPlanningWindow(rules.residentLife().dayTicks())));
        var plan = SettlementProductionPlanning.choose(rules, economy, stock, f.stores(), equipment, List.of(worker), household,
                List.of(forge, oven), List.of(), demand, 0);
        var repair = plan.step(forge.owner()).flatMap(SettlementProductionPlan.Step::preparation).orElseThrow(() -> new AssertionError(diagnostic(demand)));
        assertEquals(Optional.of(tool.item()), repair.maintenance());
        var admitted = stock.apply(new ResourceAllocationChanged(STOCK, new OwnerOperationId(economy.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, plan.sequence()), plan));
        assertTrue(admitted.allocations().acceptsPreparation(repair));
        assertEquals(2L, admitted.allocations().available(iron, Optional.empty()), "one actual ingot funds the repair");
        assertTrue(admitted.allocations().fuel(forge.owner()).isEmpty(), "the current cold repair must not take baking fuel");
        if (ovenWaiting) {
            assertEquals(Set.of(FoodCatalog.BREAD), demand.capacityRestoration().get(axe.itemKind()));
        }
        assertFalse(StationSupplyPlanning.maintenanceBacked(admitted, axe.id()), "a warehouse allocation cannot release the usable tool");
        var staged = forge.prepared(repair).apply(forge);
        assertFalse(StationSupplyPlanning.readyForMaintenanceDelivery(rules, staged, admitted, repair, 1000));
        assertFalse(StationSupplyPlanning.ready(rules, staged, admitted, equipment, 1000, 0), "a selected repair still waits for its exact target and actual materials");
        var sources = new ArrayList<>(admitted.sources().containers().values());
        sources.add(ResourceStockSource.fresh(STOCK, forge.station().containerId()));
        var input = forge.station().custody(ActorContainerItemOrder.StationPort.INPUT);
        var metal = new ResourceLot(new SubjectId("lot:repair-metal"), HOME, iron, 1, "test:station-preparation", List.of());
        var ledger = admitted.resources().issue(metal, new CustodyAccount(ContainerResourceAccounts.id(input), input, Map.of(metal.id(), 1), Map.of()));
        var delivered = ResourceStockState.fresh(STOCK, ledger, admitted.controllers(), ResourceStockSources.fresh(sources))
                .apply(new ResourceAllocationChanged(STOCK, new OwnerOperationId(economy.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, plan.sequence()), plan));
        assertTrue(StationSupplyPlanning.maintenanceBacked(delivered, axe.id()), "a complete cold repair can now release its exact borrowed tool");
        assertTrue(StationSupplyPlanning.readyForMaintenanceDelivery(rules, staged, delivered, repair, 1000));
        assertFalse(StationSupplyPlanning.ready(rules, staged, delivered, equipment, 1000, 0), "the exact tool must still arrive");
        assertEquals(damage, equipment.getFirst().item().condition().damage());
    }

    @Test void fuelForecastMatchesCommittedPortsAndCanUseTransferableIngredients() {
        String wheat = "minecraft:wheat", coal = "minecraft:coal";
        var f = batchStock(Map.of(wheat, 6, coal, 1));
        var grainOven = station("grain_oven", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var fuelOven = station("fuel_oven", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var stations = List.of(grainOven, fuelOven);
        var recipe = RULES.production().require(BakeryRecipes.BREAD);
        var food = new HouseholdFoodDemand.Demand(2, 2, 6, 0, SupplyReservePlanner.Rate.ZERO, 0);
        var ledger = f.stock().resources();
        var warehouse = ledger.accounts().get(new SubjectId("custody:batch-0"));
        var fuelLot = warehouse.lotQuantities().keySet().stream().filter(id -> ledger.lots().get(id).itemKind().equals(coal)).findFirst().orElseThrow();
        var grainLot = warehouse.lotQuantities().keySet().stream().filter(id -> ledger.lots().get(id).itemKind().equals(wheat)).findFirst().orElseThrow();
        var fuel = fuelOven.station().custody(ActorContainerItemOrder.StationPort.FUEL);
        var input = grainOven.station().custody(ActorContainerItemOrder.StationPort.INPUT);
        var withHeat = ledger.transferToNewAccount(warehouse.id(),
                new CustodyAccount(ContainerResourceAccounts.id(fuel), fuel, Map.of(fuelLot, 1), Map.of()));
        var transferable = OwnedStockFixtures.fresh(STOCK, withHeat, f.stock().controllers());
        assertEquals(0, HouseholdFuelDemand.missingBurnTicks(RULES, food, transferable, stations, f.stores(), Set.of(), Map.of(), 0));
        var split = withHeat.transferToNewAccount(warehouse.id(),
                new CustodyAccount(ContainerResourceAccounts.id(input), input, Map.of(grainLot, 6), Map.of()));
        var stranded = OwnedStockFixtures.fresh(STOCK, split, f.stock().controllers());
        assertEquals(2 * recipe.nominalBurnTicksPerBatch(RULES.workCatalog()),
                HouseholdFuelDemand.missingBurnTicks(RULES, food, stranded, stations, f.stores(), Set.of(), Map.of(), 0),
                "port heat cannot cover ingredients already locked to another station");
        var actor = new SubjectId("resident:fuel-courier");
        var carrying = new ResourceCustody.Actor(actor); var held = new SubjectId("account:carried-coal");
        var execution = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId(actor, ActorActivityKind.COURIER,
                new SubjectId("job:fuel-transport"), 1);
        var take = new ActorContainerItemOrder(execution.activityOwnerId(), actor, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(warehouse.id(), warehouse.custody(), held, carrying,
                        Optional.empty(), coal, Map.of(fuelLot, 1)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(f.stores().getFirst().id()), FLOOR, new ActorItemSlot.Pocket(0), 1, 1);
        var inTransit = ledger.transferActorOrderCold(take)
                .transferToNewAccount(warehouse.id(), new CustodyAccount(ContainerResourceAccounts.id(input), input, Map.of(grainLot, 6), Map.of()));
        var loaded = OwnedStockFixtures.fresh(STOCK, inTransit, f.stock().controllers());
        java.util.function.Function<ProductionStationOwnerState, ProductionMaterialTransit> trip = destination -> {
            var port = destination.station().custody(ActorContainerItemOrder.StationPort.FUEL);
            var portion = new ActorContainerItemOrder.Portion.Fungible(held, carrying, ContainerResourceAccounts.id(port), port,
                    Optional.empty(), coal, Map.of(fuelLot, 1));
            var place = new ActorContainerItemOrder(execution.activityOwnerId(), actor, ActorContainerItemOrder.Direction.PLACE, portion,
                    new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(destination.station(), ActorContainerItemOrder.StationPort.FUEL),
                    destination.station().workerStation(), new ActorItemSlot.Pocket(0), 2, 1);
            return new ProductionMaterialTransit(execution, place);
        };
        assertEquals(640, HouseholdFuelDemand.missingBurnTicks(RULES, food, loaded, stations, f.stores(),
                List.of(trip.apply(fuelOven)), Map.of(), 0), "a courier for another oven cannot cover this one");
        var forGrain = trip.apply(grainOven);
        assertEquals(0, HouseholdFuelDemand.missingBurnTicks(RULES, food, loaded, stations, f.stores(),
                List.of(forGrain, forGrain), Map.of(), 0));
        assertEquals(640, HouseholdFuelDemand.missingBurnTicks(RULES, food, loaded, stations, f.stores(),
                List.of(forGrain, trip.apply(fuelOven)), Map.of(), 0), "ambiguous cargo supplies neither station");
    }

    @Test void aFiniteFuelOutputStagesOnlyOneOvenAndDoesNotGiveEitherOvenFuel() {
        String wheat = "minecraft:wheat", planks = "minecraft:oak_planks";
        var f = batchStock(Map.of(wheat, 12));
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var mill = station("forecast_mill", ProductionEquipment.WOODWORKING, ProductionStationSpec.Capability.WOODWORKING);
        var oven = station("forecast_oven_a", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var second = station("forecast_oven_b", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var stations = List.of(mill, oven, second);
        var bread = RULES.production().require(BakeryRecipes.BREAD);
        var heat = ProductionFuelPolicy.batchBurnTicks(RULES.workCatalog(), bread, StationSupplyPlanning.provisioningSpeed(RULES, bread, List.of(worker)));
        int quantity = Math.toIntExact(Math.ceilDiv(heat, RULES.production().requireFuel(planks).burnTicks()));
        var output = mill.station().custody(ActorContainerItemOrder.StationPort.OUTPUT);
        var lot = new ResourceLot(new SubjectId("lot:confirmed-planks"), HOME, planks, quantity, "test:confirmed-output", List.of());
        var ledger = f.stock().resources().issue(lot, new CustodyAccount(ContainerResourceAccounts.id(output), output, Map.of(lot.id(), quantity), Map.of()));
        var sources = new ArrayList<>(f.stock().sources().containers().values());
        sources.add(ResourceStockSource.fresh(STOCK, mill.station().containerId()));
        var stock = ResourceStockState.fresh(STOCK, ledger, f.stock().controllers(), ResourceStockSources.fresh(sources));
        var demand = OwnedProductionDemand.calculate(new OwnedProductionDemand.Input(RULES, HOME, stock, f.stores(), List.of(), List.of(), household,
                stations, List.of(worker), Map.of(FoodCatalog.BREAD, 4L), List.of(), 0, new SupplyPlanningWindow(RULES.residentLife().dayTicks())));
        // The captured choice selected one batch at each oven. At admission only
        // one output load remains; that current finite arrival cannot stage both.
        var chain = List.of(new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.PlannedProcess(bread.id().value(),
                FoodCatalog.BREAD, 2, Map.of(wheat, 6L), Map.of(planks, 2L * quantity)));
        var witnesses = List.of(oven, second).stream().map(state -> new ProductionWorkplace(state.station().id(), bread.id().value(),
                1, Map.of(wheat, 3L), Map.of(planks, (long) quantity))).toList();
        var requests = new OwnedProductionDemand.Result(List.of(new OwnedProductionDemand.Request(bread, 2, false)), demand.rawShortfalls(),
                demand.blocked(), demand.toolDeficits(), demand.supply(), demand.valuation(), chain, demand.targets(), Map.of(), List.of(), List.of(),
                IndependentFoodSupply.EMPTY, Map.of(), List.of(), Optional.empty(), witnesses, Set.of());
        var economy = guardEconomy(0);
        var plan = SettlementProductionPlanning.choose(RULES, economy, stock, f.stores(), List.of(), List.of(worker), household, stations, List.of(), requests, 0);
        var orders = plan.steps().stream().flatMap(step -> step.preparation().stream()).filter(order -> order.recipe().equals(bread.id())).toList();
        assertEquals(1, orders.size(), () -> diagnostic(demand));
        var order = orders.getFirst();
        assertEquals(1, order.batches());
        var admitted = stock.apply(new ResourceAllocationChanged(STOCK, new OwnerOperationId(economy.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, plan.sequence()), plan));
        assertTrue(admitted.allocations().acceptsPreparation(order));
        assertTrue(admitted.allocations().fuel(order.producer()).isEmpty());
        assertEquals(lot.quantity(), admitted.resources().totalQuantity(HOME, planks));
    }

    @Test void datedReplenishmentDoesNotCreditUndatedBreadInTransit() {
        var f = batchStock(Map.of("minecraft:wheat", 30, "minecraft:oak_planks", 20));
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var oven = station("dated_bakery", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var input = new OwnedProductionDemand.Input(RULES, HOME, f.stock(), f.stores(), List.of(), List.of(), household,
                List.of(oven), List.of(worker), Map.of(FoodCatalog.BREAD, 10L), List.of(), 0, new SupplyPlanningWindow(RULES.residentLife().dayTicks()))
                .withNearTermNeeds(Map.of(FoodCatalog.BREAD, new ProductionRequirement(5, 1000)));
        var frame = OwnedProductionDemand.prepareComparison(input, SourcingMarket.none(), Map.of(FoodCatalog.BREAD, 4L),
                OwnedProductionDemand.TimedSupply.EMPTY);
        var alternative = frame.portfolio().orElseThrow().alternative(0);
        assertEquals(5, alternative.earlyServices().get(FoodCatalog.BREAD).quantity());
        assertEquals(0L, alternative.earlyCredits().getOrDefault(FoodCatalog.BREAD, 0L));
        assertTrue(alternative.serviceCredits().getOrDefault(FoodCatalog.BREAD, 0L) >= 4L,
                "the same cargo still covers the ordinary horizon once");
    }

    @Test void chosenBreadImportDoesNotRestartTheLocalChainAndLosingItRestoresProduction() {
        var f = batchStock(Map.of("minecraft:wheat", 30, "minecraft:oak_planks", 20, FoodCatalog.BREAD, 1));
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var oven = station("importbakery", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var input = new OwnedProductionDemand.Input(RULES, HOME, f.stock(), f.stores(), List.of(), List.of(), household,
                List.of(oven), List.of(worker), Map.of(FoodCatalog.BREAD, 10L), List.of(), 0, new SupplyPlanningWindow(RULES.residentLife().dayTicks()));
        var market = new io.farfrontier.palemirror.frontier.v3.model.supply.SourcingMarket(1_000_000_000L, 0, Map.of(),
                List.of(new io.farfrontier.palemirror.frontier.v3.model.supply.SourcingMarket.Offer("offer:bread", FoodCatalog.BREAD, 10, 1, 1, 1, 0)));
        var selected = OwnedProductionDemand.calculate(input, market, Map.of());
        assertEquals(9L, selected.supply().preferredPurchaseQuantities().get(FoodCatalog.BREAD));
        assertTrue(selected.chain().stream().noneMatch(value -> value.product().equals(FoodCatalog.BREAD)), "the finite branch must respect import selection");
        var economy = guardEconomy(0);
        var program = SettlementProductionPlanning.choose(RULES, economy, f.stock(), f.stores(), List.of(), List.of(worker), household, List.of(oven), List.of(), selected, 0);
        var accepted = OwnedProductionDemand.projectExecution(input, selected, Map.of(), OwnedProductionDemand.TimedSupply.EMPTY).demand();
        assertTrue(program.steps().isEmpty(), "executors must not manufacture the same imported loaves");
        var event = new io.farfrontier.palemirror.frontier.v3.model.ownership.SettlementEconomyEvent.ProductionPlanned(0, program);
        var persisted = io.farfrontier.palemirror.frontier.v3.persistence.SettlementEconomyCodec.event(io.farfrontier.palemirror.frontier.v3.persistence.SettlementEconomyCodec.event(event));
        assertEquals(event, persisted, "source selection must survive the same durable boundary as its execution plan");
        var inTransit = OwnedProductionDemand.projectExecution(input, selected, Map.of(FoodCatalog.BREAD, 9L), OwnedProductionDemand.TimedSupply.EMPTY).demand();
        assertEquals(0L, inTransit.supply().preferredPurchaseQuantities().getOrDefault(FoodCatalog.BREAD, 0L), "the same contracted loaves cannot remain a second purchase");
        assertTrue(inTransit.chain().stream().noneMatch(value -> value.product().equals(FoodCatalog.BREAD)));
        var restored = OwnedProductionDemand.calculate(input);
        assertTrue(restored.chain().stream().anyMatch(value -> value.product().equals(FoodCatalog.BREAD)), "a lost offer must permit local recovery");
        assertEquals(1, f.stock().resources().totalQuantity(HOME, FoodCatalog.BREAD), "a selected offer is not inventory");
        assertEquals(30, f.stock().resources().totalQuantity(HOME, "minecraft:wheat"));
        var food = new HouseholdFoodDemand.Demand(9, 9, 27, 27, io.farfrontier.palemirror.frontier.v3.model.supply.SupplyReservePlanner.Rate.of(30, 24000), 0);
        assertEquals(0, OwnedCropDemand.read(RULES, food, accepted.rawShortfalls(), program.supply()).get(ResourceSiteKind.WHEAT_FIELD));
        var hungry = new HouseholdFoodDemand.Demand(9, 9, 27, 27, food.wheatConsumption(), 6);
        assertEquals(6, OwnedCropDemand.read(RULES, hungry, Map.of(), program.supply()).get(ResourceSiteKind.WHEAT_FIELD), "unconfirmed imports cannot erase emergency recovery");
        assertTrue(OwnedCropDemand.read(RULES, food, restored.rawShortfalls(), restored.supply()).get(ResourceSiteKind.WHEAT_FIELD) > 0);
        assertTrue(OwnedCropDemand.consumption(RULES, food, selected.supply()).get(ResourceSiteKind.WHEAT_FIELD).compareTo(food.wheatConsumption()) < 0);
    }

    @Test void aBackedFirstBatchPrioritizesBothDeliveriesBeforeEitherPortIsFilled() {
        var f = batchStock(Map.of("minecraft:wheat", 30, "minecraft:oak_planks", 20));
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var oven = station("cold_bakery", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var economy = guardEconomy(0);
        var demand = OwnedProductionDemand.calculate(new OwnedProductionDemand.Input(RULES, HOME, f.stock(), f.stores(), List.of(), List.of(), household,
                List.of(oven), List.of(worker), Map.of(FoodCatalog.BREAD, 10L), List.of(), 0, new SupplyPlanningWindow(RULES.residentLife().dayTicks())));
        var plan = SettlementProductionPlanning.choose(RULES, economy, f.stock(), f.stores(), List.of(), List.of(worker), household, List.of(oven),
                List.of(), demand, 0);
        var admitted = f.stock().apply(new ResourceAllocationChanged(STOCK,
                new OwnerOperationId(economy.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, plan.sequence()), plan));
        var order = plan.step(oven.owner()).flatMap(SettlementProductionPlan.Step::preparation).orElseThrow();
        var prepared = oven.prepared(order).apply(oven);
        var needs = StationDeliveryNeeds.read(RULES, prepared, admitted, f.stores(), List.of(), FLOOR, 1000, 0);
        assertEquals(Set.of("minecraft:wheat", "minecraft:oak_planks"), needs.stream().filter(CargoDeliveryNeed::unblocksWork)
                .map(need -> ((CargoDeliveryNeed.Material) need.payload()).kind()).collect(java.util.stream.Collectors.toSet()));
        assertTrue(needs.stream().noneMatch(need -> need.priority() == CargoDeliveryNeed.Priority.LAST_INPUT));
        var port = oven.station().custody(ActorContainerItemOrder.StationPort.FUEL);
        var ledger = f.stock().resources();
        var planks = ledger.lots().values().stream().filter(lot -> lot.itemKind().equals("minecraft:oak_planks")).findFirst().orElseThrow();
        var source = ledger.accounts().values().stream().filter(account -> account.lotQuantities().containsKey(planks.id())).findFirst().orElseThrow();
        var filled = ledger.transferToNewAccount(source.id(), new CustodyAccount(ContainerResourceAccounts.id(port), port, Map.of(planks.id(), 4), Map.of()));
        var supplied = OwnedStockFixtures.fresh(STOCK, filled, f.stock().controllers()).apply(new ResourceAllocationChanged(STOCK,
                new OwnerOperationId(economy.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, plan.sequence()), plan));
        var finalInputs = StationDeliveryNeeds.read(RULES, prepared, supplied, f.stores(), List.of(), FLOOR, 1000, 0).stream()
                .filter(need -> need.priority() == CargoDeliveryNeed.Priority.LAST_INPUT).map(need -> ((CargoDeliveryNeed.Material) need.payload()).kind()).toList();
        assertEquals(List.of("minecraft:wheat"), finalInputs);
        var fuel = needs.stream().map(CargoDeliveryNeed::payload).map(CargoDeliveryNeed.Material.class::cast)
                .filter(load -> load.kind().equals("minecraft:oak_planks")).findFirst().orElseThrow();
        long assignedFuel = admitted.allocations().remaining().entrySet().stream()
                .filter(load -> load.getKey().producer().equals(oven.owner()) && load.getKey().item().equals(fuel.kind()))
                .mapToLong(Map.Entry::getValue).sum();
        assertTrue(assignedFuel > 1, "the accepted order can use more than the ignition unit");
        assertEquals(Math.min(64, assignedFuel), fuel.quantity(),
                "one urgently dispatched trip can load all assigned same-kind fuel that fits");
        assertFalse(StationSupplyPlanning.ready(RULES, prepared, admitted, List.of(), 1000, 0),
                "confirmed cargo still needs to reach the ports before hiring attendance");
    }

    @Test void changedFuelUsesTheCurrentReconciliationAndSharesTheSelectedCeilingAcrossNewStations() {
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var oven = station("prefix_fuel", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var before = batchStock(Map.of("minecraft:wheat", 60, "minecraft:oak_planks", 32, "minecraft:coal", 1));
        var input = new OwnedProductionDemand.Input(RULES, HOME, before.stock(), before.stores(), List.of(), List.of(), household,
                List.of(oven), List.of(worker), Map.of(FoodCatalog.BREAD, 20L), List.of(), 0, new SupplyPlanningWindow(24000));
        var proposal = OwnedProductionDemand.calculateDomestic(input, SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
        var original = proposal.chain().stream().filter(value -> value.product().equals(FoodCatalog.BREAD)).findFirst().orElseThrow();
        assertTrue(original.fuels().containsKey("minecraft:oak_planks"));
        var second = station("prefix_fuel_other", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var after = batchStock(Map.of("minecraft:wheat", 120, "minecraft:coal", 8));
        var current = new OwnedProductionDemand.Input(RULES, HOME, after.stock(), after.stores(), List.of(), List.of(), household,
                List.of(oven, second), List.of(worker), Map.of(FoodCatalog.BREAD, 40L), List.of(), 1, new SupplyPlanningWindow(24000));
        var scope = new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPlanningContinuation();
        var execution = scope.advance(() -> OwnedProductionDemand.projectExecution(current, proposal, Map.of(), OwnedProductionDemand.TimedSupply.EMPTY)).orElseThrow();
        assertEquals(0, scope.progress().uniqueQueries());
        var bread = execution.demand().chain().stream().filter(value -> value.product().equals(FoodCatalog.BREAD)).findFirst().orElseThrow();
        assertEquals(Set.of("minecraft:coal"), bread.fuels().keySet(), "publication cannot resurrect exhausted planks after current reconciliation used coal");
        assertTrue(bread.batches() <= original.batches(), "a second station and increased demand cannot multiply the selected recipe budget");
        var workplaces = execution.demand().workplaces().stream().filter(value -> value.recipe().equals(BakeryRecipes.BREAD.value())).toList();
        assertEquals(bread.batches(), workplaces.stream().mapToLong(ProductionWorkplace::batches).sum());
        var originalWorkplace = proposal.workplaces().stream().filter(value -> value.station().equals(oven.station().id()) && value.recipe().equals(BakeryRecipes.BREAD.value())).findFirst().orElseThrow();
        assertFalse(originalWorkplace.releases().isEmpty());
        var projectedWorkplace = workplaces.stream().filter(value -> value.station().equals(oven.station().id())).findFirst().orElseThrow();
        assertTrue(projectedWorkplace.releases().isEmpty(), "a changed fuel mix has no proof of the captured completion dates");
        assertTrue(projectedWorkplace.nextOperationBatches() <= originalWorkplace.nextOperationBatches());
        workplaces.stream().filter(value -> value.station().equals(second.station().id())).forEach(value -> {
            assertTrue(value.releases().isEmpty(), "an added workplace cannot inherit another station's completion date");
            assertTrue(value.nextOperationBatches() <= originalWorkplace.nextOperationBatches(), "an undated alternative still respects the recipe partition");
        });
        assertEquals(bread.fuels().get("minecraft:coal"), workplaces.stream().mapToLong(value -> value.fuels().getOrDefault("minecraft:coal", 0L)).sum());
        var plan = SettlementProductionPlanning.choose(RULES, guardEconomy(0), after.stock(), after.stores(), List.of(), List.of(worker), household,
                List.of(oven, second), List.of(), execution, 1);
        assertFalse(plan.steps().isEmpty());
        assertTrue(plan.steps().stream().filter(step -> step.recipe().equals(BakeryRecipes.BREAD))
                .allMatch(step -> step.preferredFuel().equals(Optional.of("minecraft:coal"))));
    }

    @Test void aFiniteAlternativeFuelPrefixKeepsTheSelectedRecoveryChain() {
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var oven = station("prefix_local_fuel", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var mill = station("prefix_local_mill", ProductionEquipment.WOODWORKING, ProductionStationSpec.Capability.WOODWORKING);
        var held = batchStock(Map.of("minecraft:wheat", 60));
        var timber = new SupplyPlanner.Process("forest:local", "minecraft:oak_log", 1, Map.of(), 0, Map.of(), 0,
                8, 8, 32, 8, Map.of(worker.id().value(), new SupplyPlanningWindow(24000).workTicks(SettlementDailySchedule.from(RULES.residentLife()))));
        var coal = new SupplyPlanner.Process("mine:unused", "minecraft:coal", 1, Map.of(), 0, Map.of(), 0,
                10000, 10000, 1, 10000, Map.of(worker.id().value(), new SupplyPlanningWindow(24000).workTicks(SettlementDailySchedule.from(RULES.residentLife()))));
        var input = new OwnedProductionDemand.Input(RULES, HOME, held.stock(), held.stores(), List.of(), List.of(), household,
                List.of(oven, mill), List.of(worker), Map.of(FoodCatalog.BREAD, 20L), List.of(timber, coal), 0, new SupplyPlanningWindow(24000));
        var unsupported = OwnedProductionDemand.calculateDomestic(input, SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
        assertTrue(unsupported.chain().isEmpty(), "a missing source witness cannot authorize the dependent bakery");
        var quote = timberQuote(timber, worker.id());
        var proposal = OwnedProductionDemand.calculateDomestic(input.withSourceWitnesses(Map.of(timber.id(), quote)), SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
        var selected = proposal.chain().stream().filter(value -> value.product().equals(FoodCatalog.BREAD)).findFirst().orElseThrow();
        assertFalse(selected.fuels().containsKey("minecraft:coal"));
        assertTrue(proposal.chain().stream().anyMatch(value -> value.process().equals(timber.id())));
        assertTrue(proposal.chain().stream().noneMatch(value -> value.process().equals(coal.id())));
        for (int availableCoal : List.of(0, 1)) {
            var actual = availableCoal == 0 ? held : batchStock(Map.of("minecraft:wheat", 60, "minecraft:coal", availableCoal));
            var current = new OwnedProductionDemand.Input(RULES, HOME, actual.stock(), actual.stores(), List.of(), List.of(), household,
                    List.of(oven, mill), List.of(worker), Map.of(FoodCatalog.BREAD, 20L), List.of(timber, coal), 1, new SupplyPlanningWindow(24000));
            var scope = new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPlanningContinuation();
            var projected = scope.advance(() -> OwnedProductionDemand.projectExecution(current, proposal, Map.of(), OwnedProductionDemand.TimedSupply.EMPTY)).orElseThrow().demand();
            assertEquals(0, scope.progress().uniqueQueries());
            var bread = projected.chain().stream().filter(value -> value.product().equals(FoodCatalog.BREAD)).findFirst().orElseThrow();
            assertEquals((long) availableCoal, bread.fuels().getOrDefault("minecraft:coal", 0L),
                    "only the actual finite alternative may enter the mix; it cannot become the source for all remaining batches");
            assertTrue(bread.fuels().entrySet().stream().anyMatch(fuel -> !fuel.getKey().equals("minecraft:coal") && fuel.getValue() > 0));
            assertTrue(projected.chain().stream().anyMatch(value -> value.process().equals(timber.id())));
            assertTrue(projected.chain().stream().noneMatch(value -> value.process().equals(coal.id())),
                    "using held coal must not admit the unselected coal producer");
        }
    }


    @Test void aRetainedBakingOrderKeepsTheCurrentStockInputOfItsSelectedFuelProducer() {
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var oven = station("retained_fuel_oven", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var mill = station("retained_fuel_mill", ProductionEquipment.WOODWORKING, ProductionStationSpec.Capability.WOODWORKING);
        var prior = batchStock(Map.of("minecraft:wheat", 6, "minecraft:oak_planks", 2));
        var targets = Map.of(FoodCatalog.BREAD, 2L);
        var economy = guardEconomy(0);
        var before = new OwnedProductionDemand.Input(RULES, HOME, prior.stock(), prior.stores(), List.of(), List.of(), household,
                List.of(oven, mill), List.of(worker), targets, List.of(), 0, new SupplyPlanningWindow(24000));
        var priorDemand = OwnedProductionDemand.calculateDomestic(before, SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
        var plan = SettlementProductionPlanning.choose(RULES, economy, prior.stock(), prior.stores(), List.of(), List.of(worker), household,
                List.of(oven, mill), List.of(), priorDemand, 0);
        var order = plan.step(oven.owner()).flatMap(SettlementProductionPlan.Step::preparation).orElseThrow();
        var retained = oven.prepared(order).apply(oven);
        var after = batchStock(Map.of("minecraft:wheat", 30, "minecraft:oak_log", 1));
        var ledger = after.stock().resources();
        var wheat = ledger.lots().values().stream().filter(lot -> lot.itemKind().equals("minecraft:wheat")).findFirst().orElseThrow();
        var source = ledger.accounts().values().stream().filter(account -> account.lotQuantities().containsKey(wheat.id())).findFirst().orElseThrow();
        var port = oven.station().custody(ActorContainerItemOrder.StationPort.INPUT);
        ledger = ledger.transferToNewAccount(source.id(), new CustodyAccount(ContainerResourceAccounts.id(port), port,
                Map.of(wheat.id(), order.materials().get("minecraft:wheat").intValue()), Map.of()));
        var current = OwnedStockFixtures.fresh(STOCK, ledger, after.stock().controllers()).apply(new ResourceAllocationChanged(STOCK,
                new OwnerOperationId(economy.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, plan.sequence()), plan));
        var point = new LocalHaul.Point(0, 0, 0);
        var lots = new HashMap<String, List<LocalHaul.Lot>>();
        for (var account : current.resources().accounts().values()) for (var entry : account.lotQuantities().entrySet()) {
            String item = current.resources().lots().get(entry.getKey()).itemKind();
            if (!account.id().equals(ContainerResourceAccounts.id(port))) lots.computeIfAbsent(item, ignored -> new ArrayList<>()).add(new LocalHaul.Lot(account.id().value(), point, entry.getValue()));
        }
        var haul = new LocalHaul(point, Map.of(oven.owner().subject().value(), point, mill.owner().subject().value(), point), lots,
                Map.of(worker.id().value(), new LocalHaul.Courier(point, 0, 1.0, 12000)), Map.of("minecraft:wheat", 64, "minecraft:oak_log", 64, "minecraft:oak_planks", 64, FoodCatalog.BREAD, 64));
        var timed = new OwnedProductionDemand.TimedSupply(Set.of(), Map.of(), Map.of(), Optional.of(haul));
        var input = new OwnedProductionDemand.Input(RULES, HOME, current, after.stores(), List.of(), List.of(), household,
                List.of(retained, mill), List.of(worker), Map.of(FoodCatalog.BREAD, 20L), List.of(), 1, new SupplyPlanningWindow(24000));
        var selected = OwnedProductionDemand.calculateDomestic(input, SourcingMarket.none(), Map.of(), timed);
        var programme = selected.definition().orElseThrow().materialProgramme().orElseThrow(() -> new AssertionError(diagnostic(selected)));
        assertTrue(programme.producers().values().stream().anyMatch(producer -> producer instanceof ProductionMaterialProgramme.Station binding
                && binding.continuing().filter(value -> value.output().equals(order.output())).isPresent()), () -> diagnostic(selected));
        assertTrue(selected.chain().stream().anyMatch(process -> process.product().equals("minecraft:oak_planks")
                && process.inputs().containsKey("minecraft:oak_log")), () -> diagnostic(selected));
        var execution = OwnedProductionDemand.projectExecution(input, selected, Map.of(), timed);
        var completionFuel = execution.completionFuels().get(order.output());
        assertNotNull(completionFuel);
        assertFalse(completionFuel.containsKey("minecraft:oak_log"), "the selected plank producer must retain the single log");
        assertTrue(completionFuel.containsKey("minecraft:oak_planks"));
        var resumed = SettlementProductionPlanning.choose(RULES, economy, current, after.stores(), List.of(), List.of(worker), household,
                List.of(retained, mill), List.of(), execution, 1);
        assertTrue(resumed.steps().stream().anyMatch(step -> step.producer().equals(mill.owner()) && step.preparation().isPresent()), () -> diagnostic(execution.demand()));

        var unavailableMill = new OwnedProductionDemand.Input(RULES, HOME, current, after.stores(), List.of(), List.of(), household,
                List.of(retained), List.of(worker), input.consumableTargets(), List.of(), input.tick(), input.window());
        var fallback = OwnedProductionDemand.projectExecution(unavailableMill, selected, Map.of(), timed);
        assertEquals(1L, fallback.completionFuels().get(order.output()).getOrDefault("minecraft:oak_log", 0L),
                "a vanished fuel producer cannot reserve the alternative");
        long expiredAt = input.tick() + RULES.goodsTrade().supplyPlanning().require(FoodCatalog.BREAD).leadTicks() + 1;
        var expired = new OwnedProductionDemand.Input(RULES, HOME, current, after.stores(), List.of(), List.of(), household,
                List.of(retained, mill), List.of(worker), input.consumableTargets(), List.of(), expiredAt, input.window());
        var later = OwnedProductionDemand.projectExecution(expired, selected, Map.of(), timed);
        assertEquals(1L, later.completionFuels().get(order.output()).getOrDefault("minecraft:oak_log", 0L),
                "an expired selected service deadline does not prevent a current fuel substitution");
    }

    @Test void aTemporaryFuelSubstitutionLeavesTheOtherSelectedRecipeItsFeedstock() {
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var oven = station("fuel_feedstock_oven", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var mill = station("fuel_feedstock_mill", ProductionEquipment.WOODWORKING, ProductionStationSpec.Capability.WOODWORKING);
        var before = batchStock(Map.of("minecraft:wheat", 12, "minecraft:coal", 4, "minecraft:oak_planks", 2));
        var targets = Map.of(FoodCatalog.BREAD, 4L, "minecraft:stick", 4L);
        var input = new OwnedProductionDemand.Input(RULES, HOME, before.stock(), before.stores(), List.of(), List.of(), household,
                List.of(oven, mill), List.of(worker), targets, List.of(), 0, new SupplyPlanningWindow(24000));
        var proposal = OwnedProductionDemand.calculateDomestic(input, SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
        assertTrue(proposal.chain().stream().anyMatch(value -> value.product().equals("minecraft:stick")
                && value.inputs().getOrDefault("minecraft:oak_planks", 0L) == 2), () -> diagnostic(proposal));
        assertTrue(proposal.chain().stream().anyMatch(value -> value.product().equals(FoodCatalog.BREAD)
                && value.fuels().containsKey("minecraft:coal")), () -> diagnostic(proposal));
        var after = batchStock(Map.of("minecraft:wheat", 12, "minecraft:oak_planks", 4));
        var current = new OwnedProductionDemand.Input(RULES, HOME, after.stock(), after.stores(), List.of(), List.of(), household,
                List.of(oven, mill), List.of(worker), targets, List.of(), 1, new SupplyPlanningWindow(24000));
        var execution = OwnedProductionDemand.projectExecution(current, proposal, Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
        var projected = execution.demand();
        var bread = projected.chain().stream().filter(value -> value.product().equals(FoodCatalog.BREAD)).findFirst().orElseThrow();
        assertTrue(bread.fuels().getOrDefault("minecraft:oak_planks", 0L) <= 2, () -> diagnostic(projected));
        var plan = SettlementProductionPlanning.choose(RULES, guardEconomy(0), after.stock(), after.stores(), List.of(), List.of(worker), household,
                List.of(oven, mill), List.of(), execution, 1);
        assertTrue(plan.steps().stream().anyMatch(step -> step.producer().equals(mill.owner()) && step.preparation().isPresent()),
                () -> diagnostic(projected));
        long oakForFuel = plan.allocations().stream().mapToLong(value -> value.fuel().getOrDefault("minecraft:oak_planks", 0L)).sum();
        long oakForInput = plan.allocations().stream().mapToLong(value -> value.materials().getOrDefault("minecraft:oak_planks", 0L)).sum();
        assertTrue(oakForFuel <= 2);
        assertEquals(2, oakForInput);
    }

    @Test void aProjectedStationCanUseItsDeliveredInputsWithoutWarehouseStock() {
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var oven = station("prefix_local_only", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var before = batchStock(Map.of("minecraft:wheat", 6, "minecraft:coal", 4));
        var input = new OwnedProductionDemand.Input(RULES, HOME, before.stock(), before.stores(), List.of(), List.of(), household,
                List.of(oven), List.of(worker), Map.of(FoodCatalog.BREAD, 2L), List.of(), 0, new SupplyPlanningWindow(24000));
        var proposal = OwnedProductionDemand.calculateDomestic(input, SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
        var ledger = before.stock().resources();
        var source = new SubjectId("custody:batch-0");
        for (var entry : List.copyOf(ledger.accounts().get(source).lotQuantities().entrySet())) {
            var port = oven.station().custody(ledger.lots().get(entry.getKey()).itemKind().equals("minecraft:wheat")
                    ? ActorContainerItemOrder.StationPort.INPUT : ActorContainerItemOrder.StationPort.FUEL);
            ledger = ledger.transferToNewAccount(source, new CustodyAccount(ContainerResourceAccounts.id(port), port, Map.of(entry.getKey(), entry.getValue()), Map.of()));
        }
        var presentations = new ArrayList<>(before.stock().sources().containers().values());
        presentations.add(ResourceStockSource.fresh(STOCK, oven.station().containerId()));
        var delivered = ResourceStockState.fresh(STOCK, ledger, before.stock().controllers(), ResourceStockSources.fresh(presentations));
        var current = new OwnedProductionDemand.Input(RULES, HOME, delivered, before.stores(), List.of(), List.of(), household,
                List.of(oven), List.of(worker), Map.of(FoodCatalog.BREAD, 2L), List.of(), 1, new SupplyPlanningWindow(24000));
        var scope = new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPlanningContinuation();
        var execution = scope.advance(() -> OwnedProductionDemand.projectExecution(current, proposal, Map.of(), OwnedProductionDemand.TimedSupply.EMPTY)).orElseThrow();
        assertEquals(0, scope.progress().uniqueQueries());
        assertTrue(execution.demand().workplaces().stream().anyMatch(value -> value.station().equals(oven.station().id()) && value.batches() > 0));
        assertTrue(execution.demand().requests().getFirst().inputsReady(), "readiness includes delivered station inputs and fuel even when the warehouse is empty");
        assertTrue(execution.unbackedProcesses().isEmpty(), "delivered station inputs are backing even when the warehouse is empty");
        var plan = SettlementProductionPlanning.choose(RULES, guardEconomy(0), delivered, before.stores(), List.of(), List.of(worker), household,
                List.of(oven), List.of(), execution, 1);
        var order = plan.step(oven.owner()).flatMap(SettlementProductionPlan.Step::preparation).orElseThrow();
        assertTrue(order.batches() > 0);
        assertTrue(order.readyBatch(RULES.production().require(order.recipe()), delivered, oven.station(), HOME).isPresent());
        assertEquals(0, delivered.resources().totalQuantity(HOME, FoodCatalog.BREAD), "admitting work cannot fabricate its output");
    }

    @Test void currentStockNetsTheSelectedBranchWithoutReenteringTheOptimizer() {
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var oven = station("prefix_stock", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var before = batchStock(Map.of("minecraft:wheat", 60, "minecraft:coal", 4));
        var input = new OwnedProductionDemand.Input(RULES, HOME, before.stock(), before.stores(), List.of(), List.of(), household,
                List.of(oven), List.of(worker), Map.of(FoodCatalog.BREAD, 20L), List.of(), 0, new SupplyPlanningWindow(24000));
        var proposal = OwnedProductionDemand.calculateDomestic(input, SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
        assertTrue(proposal.chain().stream().anyMatch(value -> value.product().equals(FoodCatalog.BREAD)));
        var after = batchStock(Map.of("minecraft:wheat", 60, "minecraft:coal", 4, FoodCatalog.BREAD, 20));
        var current = new OwnedProductionDemand.Input(RULES, HOME, after.stock(), after.stores(), List.of(), List.of(), household,
                List.of(oven), List.of(worker), Map.of(FoodCatalog.BREAD, 20L), List.of(), 1, new SupplyPlanningWindow(24000));
        var scope = new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPlanningContinuation();
        var execution = scope.advance(() -> OwnedProductionDemand.projectExecution(current, proposal, Map.of(), OwnedProductionDemand.TimedSupply.EMPTY)).orElseThrow();
        assertEquals(0, scope.progress().uniqueQueries(), "admission cannot run a economic search on the native thread");
        assertTrue(execution.unbackedProcesses().isEmpty(), "satisfied demand is not unsupported remaining work");
        assertTrue(execution.demand().requests().isEmpty());
        assertEquals(0L, execution.demand().rawShortfalls().getOrDefault("minecraft:wheat", 0L));
        var plan = SettlementProductionPlanning.choose(RULES, guardEconomy(0), after.stock(), after.stores(), List.of(), List.of(worker), household,
                List.of(oven), List.of(), execution, 1);
        assertTrue(plan.steps().isEmpty(), "a completed need must not start another batch");
    }

    @Test void aNewlyAdmittedOrderKeepsItsFuelDependencyWithoutStartingADuplicateOven() {
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var oven = station("prefix_running", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var second = station("prefix_duplicate", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var before = batchStock(Map.of("minecraft:wheat", 60, "minecraft:coal", 4));
        var input = new OwnedProductionDemand.Input(RULES, HOME, before.stock(), before.stores(), List.of(), List.of(), household,
                List.of(oven), List.of(worker), Map.of(FoodCatalog.BREAD, 20L), List.of(), 0, new SupplyPlanningWindow(24000));
        var proposal = OwnedProductionDemand.calculateDomestic(input, SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
        var economy = guardEconomy(0);
        var first = SettlementProductionPlanning.choose(RULES, economy, before.stock(), before.stores(), List.of(), List.of(worker), household,
                List.of(oven), List.of(), proposal, 0);
        var order = first.step(oven.owner()).flatMap(SettlementProductionPlan.Step::preparation).orElseThrow();
        // Fuel was consumed elsewhere while this completed proposal awaited
        // admission. The actual station order must retain its unmet obligation.
        var depleted = batchStock(Map.of("minecraft:wheat", 60));
        var admitted = depleted.stock().apply(new ResourceAllocationChanged(STOCK,
                new OwnerOperationId(economy.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, first.sequence()), first));
        var waiting = oven.prepared(order).apply(oven);
        var current = new OwnedProductionDemand.Input(RULES, HOME, admitted, depleted.stores(), List.of(), List.of(), household,
                List.of(waiting, second), List.of(worker), Map.of(FoodCatalog.BREAD, (long) order.batches()), List.of(), 1, new SupplyPlanningWindow(24000));
        var execution = OwnedProductionDemand.projectExecution(current, proposal, Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
        assertTrue(execution.continuing().contains(order.output()));
        assertTrue(execution.demand().chain().stream().noneMatch(value -> value.product().equals(FoodCatalog.BREAD)));
        assertTrue(execution.demand().supply().demands().values().stream().anyMatch(value -> value.reasons().contains(SupplyPlanner.Reason.PRODUCTION_FUEL)
                && value.purchase() + value.production() + value.recoveryProduction() > 0), "missing heat must remain actionable");
        var next = SettlementProductionPlanning.choose(RULES, economy, admitted, depleted.stores(), List.of(), List.of(worker), household,
                List.of(waiting, second), List.of(), execution, 1);
        assertEquals(List.of(order.output()), next.steps().stream().filter(value -> value.recipe().equals(BakeryRecipes.BREAD))
                .map(SettlementProductionPlan.Step::id).toList());
        assertFalse(next.steps().stream().anyMatch(value -> value.producer().equals(second.owner())));
    }

    @Test void aWaitingOrderIsKeptWhileThePlanBooksTheSameRecipeAsNewWork() {
        var keeping = FrontierRulesets.withKeptStationOrders(RULES, "test-kept-orders");
        for (var rules : List.of(RULES, keeping)) {
            var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
            var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), rules.residentLife());
            var oven = station("kept_order", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
            var second = station("kept_no_duplicate", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
            var before = batchStock(Map.of("minecraft:wheat", 60, "minecraft:coal", 8));
            var input = new OwnedProductionDemand.Input(rules, HOME, before.stock(), before.stores(), List.of(), List.of(), household,
                    List.of(oven), List.of(worker), Map.of(FoodCatalog.BREAD, 10L), List.of(), 0, new SupplyPlanningWindow(24000));
            // Calculated for the empty oven: all its bread is new work and names no waiting order.
            var fresh = OwnedProductionDemand.calculateDomestic(input, SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
            var economy = guardEconomy(0);
            var first = SettlementProductionPlanning.choose(rules, economy, before.stock(), before.stores(), List.of(), List.of(worker), household,
                    List.of(oven), List.of(), fresh, 0);
            var order = first.step(oven.owner()).flatMap(SettlementProductionPlan.Step::preparation).orElseThrow();
            var admitted = before.stock().apply(new ResourceAllocationChanged(STOCK,
                    new OwnerOperationId(economy.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, first.sequence()), first));
            var waiting = oven.prepared(order).apply(oven);
            economy = new SettlementEconomyState(economy.owner(), economy.revision(), economy.permissions(), economy.guardTarget(), economy.offerSequence(),
                    economy.pending(), economy.lastSettled(), Optional.of(first), first.sequence());
            var next = SettlementProductionPlanning.choose(rules, economy, admitted, before.stores(), List.of(), List.of(worker), household,
                    List.of(waiting, second), List.of(), fresh, 1);
            var kept = admitted.apply(new ResourceAllocationChanged(STOCK,
                    new OwnerOperationId(economy.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, next.sequence()), next));
            assertEquals(rules == keeping, waiting.withdrawUnbacked(kept.allocations()).isEmpty());
            if (rules != keeping) continue;
            assertTrue(kept.allocations().acceptsPreparation(order), "the kept order can still be supplied and started");
            assertTrue(next.steps().stream().flatMap(step -> step.preparation().stream()).mapToInt(StationSupplyOrder::batches).sum() <= 10,
                    "the kept order uses up the batches booked as new");
            var other = OwnedProductionDemand.calculateDomestic(new OwnedProductionDemand.Input(rules, HOME, before.stock(), before.stores(), List.of(), List.of(),
                    household, List.of(oven), List.of(worker), Map.of(), List.of(), 0, new SupplyPlanningWindow(24000)),
                    SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
            assertTrue(other.chain().stream().noneMatch(process -> process.product().equals(FoodCatalog.BREAD)));
            var unwanted = SettlementProductionPlanning.choose(rules, economy, admitted, before.stores(), List.of(), List.of(worker), household,
                    List.of(waiting, second), List.of(), other, 1);
            var released = admitted.apply(new ResourceAllocationChanged(STOCK,
                    new OwnerOperationId(economy.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, unwanted.sequence()), unwanted));
            assertTrue(waiting.withdrawUnbacked(released.allocations()).isPresent(), "bread nobody asks for does not hold the oven");
        }
    }

    @Test void aFuelTripToTheOvenIsFilledUpFromFreeFuelOnly() {
        var filling = FrontierRulesets.withStationFuelLot(RULES, "test-fuel-lot", 8);
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var oven = station("fuel_lot", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var carried = new HashMap<String, Long>();
        for (int coal : new int[] {3, 20}) for (var rules : List.of(RULES, filling)) {
            var before = batchStock(Map.of("minecraft:wheat", 6, "minecraft:coal", coal));
            var demand = OwnedProductionDemand.calculateDomestic(new OwnedProductionDemand.Input(rules, HOME, before.stock(), before.stores(), List.of(), List.of(),
                    household, List.of(oven), List.of(worker), Map.of(FoodCatalog.BREAD, 2L), List.of(), 0, new SupplyPlanningWindow(24000)),
                    SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
            var economy = guardEconomy(0);
            var plan = SettlementProductionPlanning.choose(rules, economy, before.stock(), before.stores(), List.of(), List.of(worker), household,
                    List.of(oven), List.of(), demand, 0);
            var step = plan.step(oven.owner()).orElseThrow();
            var after = before.stock().apply(new ResourceAllocationChanged(STOCK,
                    new OwnerOperationId(economy.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, plan.sequence()), plan));
            carried.put((rules == filling ? "filled " : "exact ") + coal, after.allocations().remaining()
                    .getOrDefault(new EconomicResourceUse(step.id(), step.producer(), step.fuelPort().orElseThrow(), "minecraft:coal"), 0L));
        }
        assertTrue(carried.get("exact 20") > 0 && carried.get("exact 20") < 8, carried::toString);
        assertEquals(8, carried.get("filled 20"), carried::toString);
        assertEquals(3, carried.get("filled 3"), carried::toString);
    }

    /** Orders were recalled whenever the stock passed the mark that merely starts a refill, then issued again. */
    @Test void aBegunRefillIsCarriedToItsTargetPastTheReorderMark() {
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var oven = station("begun_refill", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var remaining = new TreeMap<String, Long>();
        for (var profile : List.of("r14", "r15")) for (int bread : new int[] {0, 30, 40}) {
            var rules = FrontierRulesets.installed("frontier-v3-natural-solo-30-" + profile);
            var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), rules.residentLife());
            java.util.function.IntFunction<OwnedProductionDemand.Input> at = held -> {
                var goods = new TreeMap<>(Map.of("minecraft:wheat", 120, "minecraft:coal", 40));
                if (held > 0) goods.put(FoodCatalog.BREAD, held);
                var stock = batchStock(goods);
                return new OwnedProductionDemand.Input(rules, HOME, stock.stock(), stock.stores(), List.of(), List.of(), household,
                        List.of(oven), List.of(worker), Map.of(FoodCatalog.BREAD, 40L), List.of(), 0, new SupplyPlanningWindow(24000));
            };
            var proposal = OwnedProductionDemand.calculateDomestic(at.apply(0), SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
            assertTrue(proposal.supply().require(FoodCatalog.BREAD).production() > 10, () -> diagnostic(proposal));
            remaining.put(profile + " " + bread, OwnedProductionDemand.projectExecution(at.apply(bread), proposal, Map.of(),
                    OwnedProductionDemand.TimedSupply.EMPTY).demand().supply().require(FoodCatalog.BREAD).production());
        }
        assertEquals(remaining.get("r14 0"), remaining.get("r15 0"), remaining::toString);
        assertEquals(0L, remaining.get("r14 30"), remaining::toString);
        assertEquals(10L, remaining.get("r15 30"), remaining::toString);
        assertEquals(0L, remaining.get("r15 40"), "a full reserve needs nothing more");
    }

    @Test void aBegunOrderIsFinishedAfterASmallShiftOfTheForecast() {
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var kept = new TreeMap<String, Boolean>();
        for (var profile : List.of("r14", "r15")) for (var next : List.of("nothing", "other work")) {
            var rules = FrontierRulesets.installed("frontier-v3-natural-solo-30-" + profile);
            var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), rules.residentLife());
            var oven = station("begun_order", ProductionEquipment.SMELTER, ProductionStationSpec.Capability.SMELTING);
            var held = batchStock(Map.of("minecraft:oak_log", 12, "minecraft:coal", 8, "minecraft:raw_iron", 4));
            java.util.function.BiFunction<ResourceStockState, Map<String, Long>, OwnedProductionDemand.Input> at = (stock, wanted) ->
                    new OwnedProductionDemand.Input(rules, HOME, stock, held.stores(), List.of(), List.of(), household,
                            List.of(oven), List.of(worker), wanted, List.of(), 0, new SupplyPlanningWindow(24000));
            var demand = OwnedProductionDemand.calculateDomestic(at.apply(held.stock(), Map.of("minecraft:charcoal", 4L)),
                    SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
            var economy = guardEconomy(0);
            var plan = SettlementProductionPlanning.choose(rules, economy, held.stock(), held.stores(), List.of(), List.of(worker), household,
                    List.of(oven), List.of(), demand, 0);
            var order = plan.step(oven.owner()).flatMap(SettlementProductionPlan.Step::preparation).orElseThrow(() -> new AssertionError(diagnostic(demand)));
            var stock = held.stock().apply(new ResourceAllocationChanged(STOCK,
                    new OwnerOperationId(economy.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, plan.sequence()), plan));
            var begun = oven.prepared(order).apply(oven);
            // The next forecast was completed without this order: it wants nothing here, or another recipe that is ready.
            var later = OwnedProductionDemand.calculateDomestic(at.apply(held.stock(), next.equals("nothing") ? Map.of() : Map.of("minecraft:iron_ingot", 1L)),
                    SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
            var again = SettlementProductionPlanning.choose(rules, economy, stock, held.stores(), List.of(), List.of(worker), household,
                    List.of(begun), List.of(), later, 0);
            kept.put(profile + " " + next, again.step(oven.owner()).flatMap(SettlementProductionPlan.Step::preparation).filter(order::equals).isPresent());
        }
        assertEquals(Map.of("r14 nothing", false, "r14 other work", false, "r15 nothing", true, "r15 other work", false), kept);
    }

    @Test void aFuelTripToAnotherHearthLeavesHalfOfTheFreeFuelToTheOvens() {
        var filling = FrontierRulesets.withStationFuelLot(RULES, "test-hearth-lot", 8);
        var sharing = FrontierRulesets.installed("frontier-v3-natural-solo-30-r15");
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var smelter = station("hearth_lot", ProductionEquipment.SMELTER, ProductionStationSpec.Capability.SMELTING);
        var carried = new HashMap<String, Long>();
        for (int coal : new int[] {1, 5, 40}) for (var rules : List.of(filling, sharing)) {
            var before = batchStock(Map.of("minecraft:raw_iron", 1, "minecraft:coal", coal));
            var demand = OwnedProductionDemand.calculateDomestic(new OwnedProductionDemand.Input(rules, HOME, before.stock(), before.stores(), List.of(), List.of(),
                    household, List.of(smelter), List.of(worker), Map.of("minecraft:iron_ingot", 1L), List.of(), 0, new SupplyPlanningWindow(24000)),
                    SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
            var economy = guardEconomy(0);
            var plan = SettlementProductionPlanning.choose(rules, economy, before.stock(), before.stores(), List.of(), List.of(worker), household,
                    List.of(smelter), List.of(), demand, 0);
            var step = plan.step(smelter.owner()).orElseThrow();
            var after = before.stock().apply(new ResourceAllocationChanged(STOCK,
                    new OwnerOperationId(economy.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, plan.sequence()), plan));
            carried.put((rules == sharing ? "shared " : "exact ") + coal, after.allocations().remaining()
                    .getOrDefault(new EconomicResourceUse(step.id(), step.producer(), step.fuelPort().orElseThrow(), "minecraft:coal"), 0L));
        }
        assertEquals(Map.of("exact 1", 1L, "exact 5", 1L, "exact 40", 1L, "shared 1", 1L, "shared 5", 3L, "shared 40", 8L), carried);
    }

    /** A plan short of two hoes sent every working one to the forge as well, and the ripe wheat stood uncut for days. */
    @Test void aCrewShortOfHoesMendsTheSpentOnesAndKeepsCuttingWithTheRest() {
        var crew = Map.of("good", 2, "spent", 130, "worn", 90);
        assertEquals(Set.of("good", "spent", "worn"), mendable("frontier-v3-natural-solo-30-r14", crew, 4, 20), "older rules offer any damaged tool");
        assertEquals(Set.of("spent"), mendable("frontier-v3-natural-solo-30-r15", crew, 4, 20));
        assertEquals(Set.of("spent"), mendable("frontier-v3-natural-solo-30-r15", crew, 4, 200), "the spent one gives back the missing wear");
        assertEquals(Set.of("worn"), mendable("frontier-v3-natural-solo-30-r15", Map.of("good", 2, "worn", 90), 3, 180), "a lack of wear takes the most worn one");
        assertEquals(Set.of("good", "spent", "worn"), mendable("frontier-v3-natural-solo-30-r15", crew, 4, 2000));
    }
    private static Set<String> mendable(String ruleset, Map<String, Integer> hoes, int crew, int plannedWear) {
        var rules = FrontierRulesets.installed(ruleset);
        var f = batchStock(Map.of("minecraft:cobblestone", 40));
        var workers = BOOTSTRAP.settlements().getFirst().residents().stream().limit(24)
                .map(value -> HumanPopulation.initialProfile(BOOTSTRAP, value, 0)).toList();
        var household = SettlementActivityState.fresh(HOUSE, workers.stream().map(ResidentProfile::id).toList(), rules.residentLife());
        var forge = station("crew_hoes", ProductionEquipment.FORGE, ProductionStationSpec.Capability.FABRICATION);
        var gear = new ArrayList<ExactEquipmentState>();
        for (var hoe : new TreeMap<>(hoes).entrySet())
            gear.add(wornStoneHoe("item:hoe-" + hoe.getKey(), f.stores().getFirst().id(), 20 + gear.size(), hoe.getValue()));
        var needs = List.of(new EquipmentDemand("field", List.of(new ToolRequirement(ToolAbilities.TILL, 0, 1)), crew, plannedWear, 100));
        var offers = OwnedProductionDemand.prepareComparison(new OwnedProductionDemand.Input(rules, HOME, f.stock(), f.stores(), needs, gear, household,
                        List.of(forge), workers, Map.of(), List.of(), 0, new SupplyPlanningWindow(96000)),
                SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY).portfolio().orElseThrow().alternative(0).serviceDemands();
        return hoes.keySet().stream().filter(hoe -> offers.stream().flatMap(offer -> offer.optionLimits().keySet().stream())
                .anyMatch(option -> option.startsWith("service:repair:item:hoe-" + hoe + "/"))).collect(java.util.stream.Collectors.toSet());
    }
    /** One plank lay in a hearth for five days: too little for a batch, and no charcoal could be put beside it. */
    @Test void aScrapOfFuelIsToppedUpOrClearedAway() {
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var rules = FrontierRulesets.installed("frontier-v3-natural-solo-30-r15");
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), rules.residentLife());
        var oven = station("fuel_scrap", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var kept = new TreeMap<Integer, Boolean>();
        for (int planksStored : new int[] {0, 12}) {
            var goods = new TreeMap<>(Map.of("minecraft:wheat", 12, "minecraft:charcoal", 8));
            if (planksStored > 0) goods.put("minecraft:oak_planks", planksStored);
            var held = batchStock(goods, Map.of("minecraft:oak_planks", 1));
            var demand = OwnedProductionDemand.calculateDomestic(new OwnedProductionDemand.Input(rules, HOME, held.stock(), held.stores(), List.of(), List.of(),
                    household, List.of(oven), List.of(worker), Map.of(FoodCatalog.BREAD, 4L), List.of(), 0, new SupplyPlanningWindow(24000)),
                    SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
            var economy = guardEconomy(0);
            var plan = SettlementProductionPlanning.choose(rules, economy, held.stock(), held.stores(), List.of(), List.of(worker), household,
                    List.of(oven), List.of(), demand, 0);
            var order = plan.step(oven.owner()).flatMap(SettlementProductionPlan.Step::preparation).orElseThrow(() -> new AssertionError(diagnostic(demand)));
            var ledger = held.stock().resources();
            var scrap = ledger.accounts().get(new SubjectId("custody:batch-1"));
            var hearth = oven.station().custody(ActorContainerItemOrder.StationPort.FUEL);
            ledger = ledger.transferToNewAccount(scrap.id(), new CustodyAccount(ContainerResourceAccounts.id(hearth), hearth, scrap.lotQuantities(), Map.of()));
            var stock = OwnedStockFixtures.fresh(STOCK, ledger, held.stock().controllers()).apply(new ResourceAllocationChanged(STOCK,
                    new OwnerOperationId(economy.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, plan.sequence()), plan));
            var again = SettlementProductionPlanning.choose(rules, economy, stock, held.stores(), List.of(), List.of(worker), household,
                    List.of(oven.prepared(order).apply(oven)), List.of(), demand, 0);
            kept.put(planksStored, again.step(oven.owner()).flatMap(SettlementProductionPlan.Step::preparation).filter(order::equals).isPresent());
            // A courier who only promised to fetch grain for this order does not hold the hearth.
            var promised = SettlementProductionPlanning.choose(rules, economy, stock, held.stores(), List.of(), List.of(worker), household,
                    List.of(oven.prepared(order).apply(oven)), List.of(fetching(worker.id(), oven, order, stock, held.stores().getFirst().id(), "minecraft:wheat", 3)), demand, 0);
            assertEquals(planksStored > 0, promised.step(oven.owner()).flatMap(SettlementProductionPlan.Step::preparation).filter(order::equals).isPresent());
        }
        assertEquals(Map.of(0, false, 12, true), kept);
    }
    private static LogisticsJob fetching(SubjectId person, ProductionStationOwnerState station, StationSupplyOrder order, ResourceStockState stock,
            SubjectId store, String item, int count) {
        var courier = new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.LOGISTICS, HOME);
        var acquire = new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, person),
                new OwnerOperationId(courier, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.COURIER, new SubjectId("work:fetching"),
                        ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.COURIER).interruption()),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var lot = stock.resources().lots().values().stream().filter(value -> value.itemKind().equals(item)).findFirst().orElseThrow().id();
        var source = stock.resources().accounts().values().stream().filter(value -> value.lotQuantities().containsKey(lot)).findFirst().orElseThrow();
        var pocket = new ResourceCustody.Actor(person); var account = new SubjectId("custody:fetching"); var lots = Map.of(lot, count);
        var port = station.station().custody(ActorContainerItemOrder.StationPort.INPUT); var id = acquire.successor().activityOwnerId();
        var take = new ActorContainerItemOrder(id, person, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(source.id(), source.custody(), account, pocket, Optional.empty(), item, lots),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(store), FLOOR, new ActorItemSlot.Pocket(0), 1, 1);
        var place = new ActorContainerItemOrder(id, person, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(account, pocket, ContainerResourceAccounts.id(port), port, Optional.empty(), item, lots),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(station.station(), ActorContainerItemOrder.StationPort.INPUT),
                FLOOR, new ActorItemSlot.Pocket(0), 2, 1);
        return new LogisticsJob(acquire, station.owner(), new SubjectId("delivery:fetching"), new LogisticsJob.Materials(new CargoTrip(take, place)),
                LogisticsJob.Phase.TO_SOURCE, FLOOR, Optional.empty(), 1, Optional.of(new EconomicResourceUse(order.output(), station.owner(), port, item)));
    }

    /** With several broken hoes each forecast named another one, and the smith repaired none. */
    @Test void aBegunRepairIsNotExchangedForAnotherWornTool() {
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var forge = station("begun_repair", ProductionEquipment.FORGE, ProductionStationSpec.Capability.FABRICATION);
        var kept = new TreeMap<String, Boolean>();
        for (var profile : List.of("r14", "r15")) for (int damage : new int[] {130, 12}) {
            var rules = FrontierRulesets.installed("frontier-v3-natural-solo-30-" + profile);
            var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), rules.residentLife());
            var f = batchStock(Map.of("minecraft:cobblestone", 8));
            java.util.function.BiFunction<String, Integer, ExactEquipmentState> hoe = (name, worn) -> {
                var tool = new ExactItemStack(new SubjectId("item:" + name), HOME, "minecraft:stone_hoe", 1,
                        new InventoryCustody.ContainerSlot(f.stores().getFirst().id(), name.equals("first") ? 20 : 21), new ItemCondition(131, worn));
                return ExactEquipmentState.fresh(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.EXACT_CUSTODY, tool.id()),
                        tool, Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION)));
            };
            var needs = List.of(new EquipmentDemand("field", List.of(new ToolRequirement(ToolAbilities.TILL, 0, 1)), 1, 20, 100));
            java.util.function.Function<ExactEquipmentState, OwnedProductionDemand.Result> forecast = gear -> OwnedProductionDemand.calculate(
                    new OwnedProductionDemand.Input(rules, HOME, f.stock(), f.stores(), needs, List.of(gear),
                            household, List.of(forge), List.of(worker), Map.of(), List.of(), 0, new SupplyPlanningWindow(24000)));
            var first = hoe.apply("first", 130); var second = hoe.apply("second", 130);
            var plan = SettlementProductionPlanning.choose(rules, guardEconomy(0), f.stock(), f.stores(), List.of(first, second), List.of(worker), household,
                    List.of(forge), List.of(), forecast.apply(first), 0);
            var order = plan.step(forge.owner()).orElseThrow().preparation().orElseThrow();
            var stock = f.stock().apply(new ResourceAllocationChanged(STOCK,
                    new OwnerOperationId(plan.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, plan.sequence()), plan));
            var again = SettlementProductionPlanning.choose(rules, guardEconomy(0), stock, f.stores(), List.of(hoe.apply("first", damage), second), List.of(worker), household,
                    List.of(forge.prepared(order).apply(forge)), List.of(), forecast.apply(second), 0);
            kept.put(profile + " " + damage, again.step(forge.owner()).flatMap(SettlementProductionPlan.Step::preparation).filter(order::equals).isPresent());
        }
        assertEquals(Map.of("r14 130", false, "r14 12", false, "r15 130", true, "r15 12", false), kept);
    }

    @Test void aTripForOneRepairBringsMaterialForTheNextOnes() {
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var forge = station("repair_trip", ProductionEquipment.FORGE, ProductionStationSpec.Capability.FABRICATION);
        var carried = new HashMap<String, Long>();
        for (int cobble : new int[] {1, 5, 40}) for (String profile : List.of("r14", "r15")) {
            var rules = FrontierRulesets.installed("frontier-v3-natural-solo-30-" + profile);
            var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), rules.residentLife());
            var f = batchStock(Map.of("minecraft:cobblestone", cobble));
            var tool = new ExactItemStack(new SubjectId("item:trip-repair"), HOME, "minecraft:stone_hoe", 1,
                    new InventoryCustody.ContainerSlot(f.stores().getFirst().id(), 20), new ItemCondition(131, 130));
            var gear = ExactEquipmentState.fresh(new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.EXACT_CUSTODY, tool.id()),
                    tool, Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION)));
            var needs = List.of(new EquipmentDemand("field", List.of(new ToolRequirement(ToolAbilities.TILL, 0, 1)), 1, 20, 100));
            var demand = OwnedProductionDemand.calculate(new OwnedProductionDemand.Input(rules, HOME, f.stock(), f.stores(), needs, List.of(gear),
                    household, List.of(forge), List.of(worker), Map.of(), List.of(), 0, new SupplyPlanningWindow(24000)));
            var plan = SettlementProductionPlanning.choose(rules, guardEconomy(0), f.stock(), f.stores(), List.of(gear), List.of(worker), household,
                    List.of(forge), List.of(), demand, 0);
            var step = plan.step(forge.owner()).orElseThrow();
            var order = step.preparation().orElseThrow();
            assertEquals(Optional.of(tool), order.maintenance());
            assertEquals(Map.of("minecraft:cobblestone", 1), order.materials(), "the order itself stays the same");
            var after = f.stock().apply(new ResourceAllocationChanged(STOCK,
                    new OwnerOperationId(plan.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, plan.sequence()), plan));
            carried.put(profile + " " + cobble, after.allocations().remaining()
                    .getOrDefault(new EconomicResourceUse(step.id(), step.producer(), step.input(), "minecraft:cobblestone"), 0L));
        }
        assertEquals(Map.of("r14 1", 1L, "r14 5", 1L, "r14 40", 1L, "r15 1", 1L, "r15 5", 3L, "r15 40", 8L), carried);
    }

    @Test void anAdmittedCoalBatchCanReceiveAFinitePlankPrefixWithoutLosingItsUnmetFuelNeed() {
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var oven = station("prefix_completion", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var second = station("prefix_no_duplicate", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var before = batchStock(Map.of("minecraft:wheat", 60, "minecraft:coal", 4));
        var input = new OwnedProductionDemand.Input(RULES, HOME, before.stock(), before.stores(), List.of(), List.of(), household,
                List.of(oven), List.of(worker), Map.of(FoodCatalog.BREAD, 20L), List.of(), 0, new SupplyPlanningWindow(24000));
        var proposal = OwnedProductionDemand.calculateDomestic(input, SourcingMarket.none(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
        var economy = guardEconomy(0);
        var first = SettlementProductionPlanning.choose(RULES, economy, before.stock(), before.stores(), List.of(), List.of(worker), household,
                List.of(oven), List.of(), proposal, 0);
        var order = first.step(oven.owner()).flatMap(SettlementProductionPlan.Step::preparation).orElseThrow();
        var actual = batchStock(Map.of("minecraft:wheat", 60, "minecraft:oak_planks", 4));
        var admitted = actual.stock().apply(new ResourceAllocationChanged(STOCK,
                new OwnerOperationId(economy.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, first.sequence()), first));
        var waiting = oven.prepared(order).apply(oven);
        var current = new OwnedProductionDemand.Input(RULES, HOME, admitted, actual.stores(), List.of(), List.of(), household,
                List.of(waiting, second), List.of(worker), Map.of(FoodCatalog.BREAD, (long) order.batches()), List.of(), 1, new SupplyPlanningWindow(24000));
        var execution = OwnedProductionDemand.projectExecution(current, proposal, Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
        assertTrue(execution.demand().supply().require("minecraft:coal").purchase() > 0,
                "a finite prefix cannot erase the unmet heat of the existing order");
        economy = new SettlementEconomyState(economy.owner(), economy.revision(), economy.permissions(), economy.guardTarget(), economy.offerSequence(),
                economy.pending(), economy.lastSettled(), Optional.of(first), first.sequence());
        var next = SettlementProductionPlanning.choose(RULES, economy, admitted, actual.stores(), List.of(), List.of(worker), household,
                List.of(waiting, second), List.of(), execution, 1);
        var stock = admitted.apply(new ResourceAllocationChanged(STOCK,
                new OwnerOperationId(economy.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, next.sequence()), next));
        var needs = StationDeliveryNeeds.read(RULES, waiting, stock, actual.stores(), List.of(), FLOOR, 1000, 1);
        var plank = needs.stream().map(CargoDeliveryNeed::payload).filter(CargoDeliveryNeed.Material.class::isInstance)
                .map(CargoDeliveryNeed.Material.class::cast).filter(load -> load.kind().equals("minecraft:oak_planks")).findFirst().orElseThrow();
        assertTrue(plank.quantity() > 0 && plank.quantity() <= 4);
        assertTrue(stock.allocations().retains(waiting.owner(), order.output()), "the same admitted meal supply continues");
        assertFalse(next.steps().stream().anyMatch(step -> step.producer().equals(second.owner())),
                "financing the current batch is not another promise of the same bread");
        assertEquals(0, stock.resources().totalQuantity(HOME, FoodCatalog.BREAD));
    }

    @Test void unsupportedSticksOrderReleasesTheWorkshopForAvailableTimber() {
        var f = batchStock(Map.of("minecraft:oak_log", 8));
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var workshop = station("renewal_wood", ProductionEquipment.WOODWORKING, ProductionStationSpec.Capability.WOODWORKING);
        var sticks = new StationSupplyOrder(workshop.owner(), 1, new ProductionRecipe.Id("pale_mirror:sticks_birch"), 1,
                Map.of("minecraft:birch_planks", 2), Optional.empty(), new SubjectId("lot:old-sticks"));
        var waiting = workshop.prepared(sticks).apply(workshop);
        var economy = guardEconomy(0);
        var demand = OwnedProductionDemand.calculate(new OwnedProductionDemand.Input(RULES, HOME, f.stock(), f.stores(), List.of(), List.of(), household,
                List.of(waiting), List.of(worker), Map.of("minecraft:oak_planks", 4L), List.of(), 0, new SupplyPlanningWindow(RULES.residentLife().dayTicks())));
        var plan = SettlementProductionPlanning.choose(RULES, economy, f.stock(), f.stores(), List.of(), List.of(worker), household, List.of(waiting), List.of(), demand, 0);
        var admitted = f.stock().apply(new ResourceAllocationChanged(STOCK, new OwnerOperationId(economy.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, plan.sequence()), plan));
        assertFalse(admitted.allocations().acceptsPreparation(sticks));
        var released = waiting.withdrawUnbacked(admitted.allocations()).orElseThrow().apply(waiting);
        assertTrue(released.canPrepare());
        assertThrows(IllegalArgumentException.class, () -> released.prepared(sticks));
        var successor = SettlementProductionPlanning.choose(RULES, economy, admitted, f.stores(), List.of(), List.of(worker), household,
                List.of(released), List.of(), demand, 0).step(released.owner()).flatMap(SettlementProductionPlan.Step::preparation).orElseThrow();
        assertEquals(new ProductionRecipe.Id("pale_mirror:oak_planks"), successor.recipe());
        assertNotEquals(sticks.output(), successor.output());
    }

    @Test void aPreviouslyBackedUnstartedOrderCannotKeepTheWorkshopAfterTheSelectedChainChanges() {
        var f = batchStock(Map.of("minecraft:oak_log", 8, "minecraft:birch_log", 8, "minecraft:birch_planks", 2));
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var workshop = station("reselected_wood", ProductionEquipment.WOODWORKING, ProductionStationSpec.Capability.WOODWORKING);
        var economy = guardEconomy(0);
        var initial = OwnedProductionDemand.calculate(new OwnedProductionDemand.Input(RULES, HOME, f.stock(), f.stores(), List.of(), List.of(), household,
                List.of(workshop), List.of(worker), Map.of("minecraft:stick", 4L), List.of(), 0, new SupplyPlanningWindow(RULES.residentLife().dayTicks())));
        var first = SettlementProductionPlanning.choose(RULES, economy, f.stock(), f.stores(), List.of(), List.of(worker), household, List.of(workshop), List.of(), initial, 0);
        var order = first.step(workshop.owner()).flatMap(SettlementProductionPlan.Step::preparation).orElseThrow();
        String nextProduct = order.recipe().value().equals("pale_mirror:oak_planks") ? "minecraft:birch_planks" : "minecraft:oak_planks";
        var admitted = f.stock().apply(new ResourceAllocationChanged(STOCK, new OwnerOperationId(economy.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, first.sequence()), first));
        assertTrue(admitted.allocations().acceptsPreparation(order));
        var waiting = workshop.prepared(order).apply(workshop);
        economy = new SettlementEconomyState(economy.owner(), economy.revision(), economy.permissions(), economy.guardTarget(), economy.offerSequence(),
                economy.pending(), economy.lastSettled(), Optional.of(first), first.sequence());
        // A physically supplied promise has left the additional chain because
        // it already covers its root. That batch must finish, not churn.
        var sourceAccount = f.stock().resources().accounts().values().stream()
                .filter(account -> account.custody().equals(new ResourceCustody.Container(f.stores().getFirst().id()))).findFirst().orElseThrow();
        var inputLots = new TreeMap<SubjectId, Integer>();
        order.materials().forEach((kind, count) -> FungibleResourceCustodySupport.selectAtAccount(f.stock().resources(), sourceAccount.id(), HOME, kind, count)
                .orElseThrow().lotQuantities().forEach((lot, quantity) -> inputLots.merge(lot, quantity, Math::addExact)));
        var port = workshop.station().custody(ActorContainerItemOrder.StationPort.INPUT);
        var ledger = f.stock().resources().transferToNewAccount(sourceAccount.id(), new CustodyAccount(ContainerResourceAccounts.id(port), port, inputLots, Map.of()));
        var supplied = OwnedStockFixtures.fresh(STOCK, ledger, f.stock().controllers())
                .apply(new ResourceAllocationChanged(STOCK, new OwnerOperationId(economy.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, first.sequence()), first));
        var suppliedNeeds = OwnedProductionDemand.calculate(new OwnedProductionDemand.Input(RULES, HOME, supplied, f.stores(), List.of(), List.of(), household,
                List.of(waiting), List.of(worker), Map.of(nextProduct, 4L, RULES.production().require(order.recipe()).product().itemKind(),
                    (long) order.batches() * RULES.production().require(order.recipe()).product().quantity()), List.of(), 1,
                new SupplyPlanningWindow(RULES.residentLife().dayTicks())));
        assertTrue(suppliedNeeds.definition().orElseThrow().completions().stream().anyMatch(completion ->
                completion.preparation().filter(order::equals).isPresent()),
                "the forecast must identify completion of the existing supplied order");
        var keep = SettlementProductionPlanning.choose(RULES, economy, supplied, f.stores(), List.of(), List.of(worker), household,
                List.of(waiting), List.of(), suppliedNeeds, 1);
        assertEquals(order.output(), keep.step(waiting.owner()).orElseThrow().id(), "completion retains its identity instead of creating another order");
        supplied = supplied.apply(new ResourceAllocationChanged(STOCK, new OwnerOperationId(economy.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, keep.sequence()), keep));
        assertTrue(waiting.withdrawUnbacked(supplied.allocations()).isEmpty(), "a supplied promise cannot be cancelled by its own coverage");
        var changed = OwnedProductionDemand.calculate(new OwnedProductionDemand.Input(RULES, HOME, admitted, f.stores(), List.of(), List.of(), household,
                List.of(waiting), List.of(worker), Map.of(nextProduct, 4L), List.of(), 1, new SupplyPlanningWindow(RULES.residentLife().dayTicks())));
        assertFalse(changed.chain().isEmpty(), () -> "the alternative must actually be selected; prior=" + order.recipe() + "; requests=" + changed.requests());
        assertTrue(changed.chain().stream().noneMatch(process -> process.process().equals(order.recipe().value())));
        var revised = SettlementProductionPlanning.choose(RULES, economy, admitted, f.stores(), List.of(), List.of(worker), household, List.of(waiting), List.of(), changed, 1);
        admitted = admitted.apply(new ResourceAllocationChanged(STOCK, new OwnerOperationId(economy.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, revised.sequence()), revised));
        var released = waiting.withdrawUnbacked(admitted.allocations()).orElseThrow().apply(waiting);
        assertTrue(released.canPrepare());
        var successor = SettlementProductionPlanning.choose(RULES, economy, admitted, f.stores(), List.of(), List.of(worker), household,
                List.of(released), List.of(), changed, 1).step(released.owner()).flatMap(SettlementProductionPlan.Step::preparation).orElseThrow();
        assertEquals(nextProduct, RULES.production().require(successor.recipe()).product().itemKind());
        assertNotEquals(order.output(), successor.output());
    }

    @Test void unbackedCurrentOrderCannotEraseTheSelectedRecipesDeliveredInputBuffer() {
        String wheat = "minecraft:wheat";
        var oven = station("idle_buffer_bakery", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var port = oven.station().custody(ActorContainerItemOrder.StationPort.INPUT);
        var account = ContainerResourceAccounts.id(port); var grain = new SubjectId("lot:delivered-grain");
        var ledger = new FungibleResourceLedger(Map.of(grain, new ResourceLot(grain, HOME, wheat, 6, "delivered input", List.of())),
                Map.of(), Map.of(account, new CustodyAccount(account, port, Map.of(grain, 6), Map.of())), Map.of());
        var stock = OwnedStockFixtures.fresh(STOCK, ledger, Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION)));
        var order = new StationSupplyOrder(oven.owner(), 1, BakeryRecipes.BREAD, 1, Map.of(wheat, 3), Optional.empty(), new SubjectId("lot:old-bread"));
        var staged = oven.prepared(order).apply(oven);
        var step = new SettlementProductionPlan.Step(order.output(), oven.owner(), order.recipe(), SettlementProductionPlan.Phase.SUPPLY,
                port, Optional.of(oven.station().custody(ActorContainerItemOrder.StationPort.FUEL)), order.materials(), Optional.of(order),
                Map.of("minecraft:coal", 1600L), Optional.of("minecraft:coal"), 320, 320, Map.of());
        var owner = new CanonicalOwnerId(BOOTSTRAP.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME);
        var prior = new SettlementProductionPlan(owner, 1, Set.of(), Set.of(wheat, "minecraft:coal"), List.of(step), Map.of(),
                List.of(), new SupplyPlanner.Plan(Map.of()), Map.of(), List.of());
        stock = stock.apply(new ResourceAllocationChanged(STOCK, new OwnerOperationId(owner, OwnerOperationId.Kind.RESOURCE_ALLOCATE, 1), prior));
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var economy = new SettlementEconomyState(owner, 0, new ResidentWorkPermissions(Map.of(ResidentWorkKind.PRODUCTION, Set.of(worker.id()))),
                0, 0, Optional.empty(), Optional.empty(), Optional.of(prior), 1);
        var selected = new OwnedProductionDemand.Result(List.of(new OwnedProductionDemand.Request(RULES.production().require(BakeryRecipes.BREAD), 2, true)),
                Map.of("minecraft:coal", 1L), Map.of(), List.of(), new SupplyPlanner.Plan(Map.of()),
                new GoodsProductionPricing.Assessment(Map.of(), Map.of(), List.of()),
                List.of(new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.PlannedProcess(BakeryRecipes.BREAD.value(), FoodCatalog.BREAD, 2, Map.of(wheat, 6L), Map.of("minecraft:coal", 1L))),
                Map.of(FoodCatalog.BREAD, 2L));
        var plan = SettlementProductionPlanning.choose(RULES, economy, stock, List.of(), List.of(), List.of(worker), household,
                List.of(staged), List.of(), selected, 1);
        var admitted = stock.apply(new ResourceAllocationChanged(STOCK, new OwnerOperationId(owner, OwnerOperationId.Kind.RESOURCE_ALLOCATE, 2), plan));
        assertTrue(plan.step(oven.owner()).isEmpty(), "missing heat cannot manufacture a funded order");
        assertEquals(0, admitted.allocations().stationReclaimable(admitted, oven.station(), ActorContainerItemOrder.StationPort.INPUT, wheat),
                "dropping an unbacked candidate must preserve the physically delivered input for the still-selected recipe");
    }

    @Test void fuelTooLittleForABatchLeavesTheOvenUnlessStorageCanAddToIt() {
        var oven = station("stranded_bakery", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var compartment = oven.station().custody(ActorContainerItemOrder.StationPort.FUEL);
        var account = ContainerResourceAccounts.id(compartment);
        var economy = guardEconomy(0).owner();
        for (int stored : List.of(0, 5)) for (String item : List.of("minecraft:birch_planks", "minecraft:coal")) {
            var fuel = new SubjectId("lot:stranded"); var spare = new SubjectId("lot:spare");
            var lots = new HashMap<SubjectId, ResourceLot>(Map.of(fuel, new ResourceLot(fuel, HOME, item, 1, "remainder", List.of())));
            var accounts = new HashMap<SubjectId, CustodyAccount>(Map.of(account, new CustodyAccount(account, compartment, Map.of(fuel, 1), Map.of())));
            if (stored > 0) {
                var place = new ResourceCustody.Container(STORE); var id = ContainerResourceAccounts.id(place);
                lots.put(spare, new ResourceLot(spare, HOME, item, stored, "stored", List.of()));
                accounts.put(id, new CustodyAccount(id, place, Map.of(spare, stored), Map.of()));
            }
            var stock = OwnedStockFixtures.fresh(STOCK, new FungibleResourceLedger(lots, Map.of(), accounts, Map.of()), Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION)));
            var decision = new SettlementProductionPlan(economy, 1, Set.of(STORE), Set.of(item),
                    List.of(), Map.of(), List.of(), new SupplyPlanner.Plan(Map.of()), Map.of(), List.of());
            var idle = stock.apply(new ResourceAllocationChanged(STOCK, new OwnerOperationId(economy, OwnerOperationId.Kind.RESOURCE_ALLOCATE, 1), decision));
            var needs = StationDeliveryNeeds.read(RULES, oven, idle, List.of(), List.of(), FLOOR, 1000, 0).stream()
                    .filter(CargoDeliveryNeed::fungibleCollection).map(CargoDeliveryNeed::payload).toList();
            boolean stranded = stored == 0 && item.endsWith("planks");
            assertEquals(stranded ? List.of(new CargoDeliveryNeed.Material(item, 1)) : List.of(), needs, item + " with " + stored + " stored");
        }
    }

    @Test void aReleasedOvenReturnsUsefulFuelAndAReplacementOrderProtectsIt() {
        var oven = station("reclaim_bakery", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var compartment = oven.station().custody(ActorContainerItemOrder.StationPort.FUEL);
        var account = ContainerResourceAccounts.id(compartment);
        var fuel = new SubjectId("lot:reclaim-coal");
        var ledger = new FungibleResourceLedger(Map.of(fuel, new ResourceLot(fuel, HOME, "minecraft:coal", 2, "finite fuel", List.of())),
                Map.of(), Map.of(account, new CustodyAccount(account, compartment, Map.of(fuel, 2), Map.of())), Map.of());
        var stock = OwnedStockFixtures.fresh(STOCK, ledger, Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION)));
        var economy = guardEconomy(0).owner();
        var decision = new SettlementProductionPlan(economy, 1, Set.of(STORE), Set.of("minecraft:coal"),
                List.of(), Map.of("minecraft:coal", 2L), List.of(), new SupplyPlanner.Plan(Map.of()), Map.of(), List.of());
        var released = stock.apply(new ResourceAllocationChanged(STOCK,
                new OwnerOperationId(economy, OwnerOperationId.Kind.RESOURCE_ALLOCATE, 1), decision));
        var need = StationDeliveryNeeds.read(RULES, oven, released, List.of(), List.of(), FLOOR, 1000, 0)
                .stream().filter(CargoDeliveryNeed::fungibleCollection).findFirst().orElseThrow();
        var pickup = ((CargoDeliveryNeed.Collect) need.route()).pickup();
        assertEquals(compartment, pickup.custody());
        assertEquals(new CargoDeliveryNeed.Material("minecraft:coal", 2), need.payload());
        var resident = BOOTSTRAP.settlements().getFirst().residents().getFirst().id();
        var take = new ActorContainerItemOrder(new SubjectId("work:courier-reclaim"), resident, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(account, compartment, new SubjectId("custody:reclaim-actor"), new ResourceCustody.Actor(resident),
                        Optional.empty(), "minecraft:coal", Map.of(fuel, 2)), pickup.pickupPort(), pickup.station(), new ActorItemSlot.Pocket(0), 0, 1);
        assertTrue(released.allocations().permitsStationPickup(released, take));

        var order = new StationSupplyOrder(oven.owner(), 1, BakeryRecipes.BREAD, 1, Map.of("minecraft:wheat", 3),
                Optional.empty(), new SubjectId("lot:reclaim-replacement"));
        var step = new SettlementProductionPlan.Step(order.output(), oven.owner(), order.recipe(), SettlementProductionPlan.Phase.SUPPLY,
                oven.station().custody(ActorContainerItemOrder.StationPort.INPUT), Optional.of(compartment),
                order.materials(), Optional.of(order), Map.of("minecraft:coal", 1600L), Optional.of("minecraft:coal"), 320, 0, Map.of());
        var replacement = new SettlementProductionPlan(economy, 2, Set.of(STORE), Set.of("minecraft:coal"),
                List.of(step), Map.of("minecraft:coal", 2L), List.of(), new SupplyPlanner.Plan(Map.of()), Map.of(), List.of());
        var committed = released.apply(new ResourceAllocationChanged(STOCK,
                new OwnerOperationId(economy, OwnerOperationId.Kind.RESOURCE_ALLOCATE, 2), replacement));
        assertFalse(committed.allocations().permitsStationPickup(committed, take));
        assertFalse(StationDeliveryNeeds.read(RULES, oven, committed, List.of(), List.of(), FLOOR, 1000, 0)
                .stream().anyMatch(CargoDeliveryNeed::fungibleCollection));
    }

    @Test void aContractedIngredientReducesRemainingImportWithoutInventingExecutableStock() {
        var f = batchStock(Map.of("minecraft:oak_planks", 20));
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var oven = station("importgrain", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var input = new OwnedProductionDemand.Input(RULES, HOME, f.stock(), f.stores(), List.of(), List.of(), household,
                List.of(oven), List.of(worker), Map.of(FoodCatalog.BREAD, 10L), List.of(), 0, new SupplyPlanningWindow(RULES.residentLife().dayTicks()));
        var market = new io.farfrontier.palemirror.frontier.v3.model.supply.SourcingMarket(1_000_000_000L, 0, Map.of(),
                List.of(new io.farfrontier.palemirror.frontier.v3.model.supply.SourcingMarket.Offer("offer:grain", "minecraft:wheat", 30, 1, 1, 1, 0)));
        var selected = OwnedProductionDemand.calculate(input, market, Map.of());
        assertEquals(30L, selected.supply().preferredPurchaseQuantities().get("minecraft:wheat"));
        var program = SettlementProductionPlanning.choose(RULES, guardEconomy(0), f.stock(), f.stores(), List.of(), List.of(worker), household, List.of(oven), List.of(), selected, 0);
        assertTrue(program.steps().isEmpty(), "quoted ingredients cannot admit an actual station load");
        for (long arriving : List.of(0L, 15L, 30L)) {
            var current = OwnedProductionDemand.projectExecution(input, selected, Map.of("minecraft:wheat", arriving), OwnedProductionDemand.TimedSupply.EMPTY).demand();
            assertEquals(30L - arriving, current.supply().preferredPurchaseQuantities().getOrDefault("minecraft:wheat", 0L));
            var physical = SettlementProductionPlanning.choose(RULES, guardEconomy(0), f.stock(), f.stores(), List.of(), List.of(worker), household, List.of(oven), List.of(), current, 0);
            assertTrue(physical.steps().isEmpty(), "even a contracted arrival remains unavailable to inventory admission");
        }
        var stocked = batchStock(Map.of("minecraft:oak_planks", 20, "minecraft:wheat", 30));
        var ledger = stocked.stock().resources(); var accounts = new TreeMap<>(ledger.accounts());
        var lot = ledger.lots().values().stream().filter(value -> value.itemKind().equals("minecraft:wheat")).findFirst().orElseThrow().id();
        for (var account : List.copyOf(accounts.values())) if (account.lotQuantities().containsKey(lot)) {
            var remainder = new TreeMap<>(account.lotQuantities()); remainder.remove(lot);
            accounts.put(account.id(), new CustodyAccount(account.id(), account.custody(), remainder, Map.of()));
        }
        var port = oven.station().custody(ActorContainerItemOrder.StationPort.INPUT); var account = ContainerResourceAccounts.id(port);
        accounts.put(account, new CustodyAccount(account, port, Map.of(lot, 30), Map.of()));
        var portStock = OwnedStockFixtures.fresh(STOCK, new FungibleResourceLedger(ledger.lots(), Map.of(), accounts, Map.of()), Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION)));
        var portInput = new OwnedProductionDemand.Input(RULES, HOME, portStock, stocked.stores(), List.of(), List.of(), household,
                List.of(oven), List.of(worker), input.consumableTargets(), List.of(), 0, input.window());
        assertEquals(0L, OwnedProductionDemand.projectExecution(portInput, selected, Map.of(), OwnedProductionDemand.TimedSupply.EMPTY).demand().supply().preferredPurchaseQuantities().getOrDefault("minecraft:wheat", 0L),
                "moving the shipment into its idle oven cannot recreate its import demand");
        long reference = RULES.goodsTrade().policies().get(GoodsPolicyKind.PUBLIC_SETTLEMENT).stream()
                .filter(policy -> policy.itemKind().equals("minecraft:wheat")).findFirst().orElseThrow().minimumSellPrice().raw();
        var parityMarket = new SourcingMarket(1_000_000_000L, 0, Map.of(), List.of(new SourcingMarket.Offer(
                "offer:grain-at-parity", "minecraft:wheat", 30, reference, reference, 1, 1, 1)));
        assertEquals(0L, OwnedProductionDemand.calculate(portInput, parityMarket, Map.of()).supply().preferredPurchaseQuantities().getOrDefault("minecraft:wheat", 0L),
                "a fresh plan must see the idle oven input; no replacement saving justifies rebuying it");
        var delivered = batchStock(Map.of("minecraft:oak_planks", 20, "minecraft:wheat", 6));
        var second = station("importgrainsecond", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING);
        var firstOrder = new StationSupplyOrder(oven.owner(), 1, BakeryRecipes.BREAD, 1, Map.of("minecraft:wheat", 3), Optional.empty(), new SubjectId("lot:first-order"));
        var secondOrder = new StationSupplyOrder(second.owner(), 1, BakeryRecipes.BREAD, 1, Map.of("minecraft:wheat", 3), Optional.empty(), new SubjectId("lot:second-order"));
        var nextInput = new OwnedProductionDemand.Input(RULES, HOME, delivered.stock(), delivered.stores(), List.of(), List.of(), household,
                List.of(oven.prepared(firstOrder).apply(oven), second.prepared(secondOrder).apply(second)), List.of(worker), input.consumableTargets(), List.of(), 0, input.window());
        var outstanding = OwnedProductionDemand.projectExecution(nextInput, selected, Map.of(), OwnedProductionDemand.TimedSupply.EMPTY).demand();
        assertEquals(24L, outstanding.supply().preferredPurchaseQuantities().get("minecraft:wheat"), "two promised loaves still require both independent station loads");
        assertEquals(0, f.stock().resources().totalQuantity(HOME, "minecraft:wheat"));
    }

    @Test void unrelatedCarriedItemsStayInCustodyWithoutBecomingUnpricedSupplyNodes() {
        String decoration = "minecraft:poppy";
        assertFalse(RULES.goodsTrade().supplyPlanning().commodities().containsKey(decoration));
        var f = batchStock(Map.of(decoration, 1, "minecraft:wheat", 3, "minecraft:coal", 1));
        var worker = HumanPopulation.initialProfile(BOOTSTRAP, BOOTSTRAP.settlements().getFirst().residents().getFirst(), 0);
        var ledger = f.stock().resources(); var accounts = new TreeMap<>(ledger.accounts());
        var lot = ledger.lots().values().stream().filter(value -> value.itemKind().equals(decoration)).findFirst().orElseThrow().id();
        for (var account : List.copyOf(accounts.values())) if (account.lotQuantities().containsKey(lot)) {
            var remainder = new TreeMap<>(account.lotQuantities()); remainder.remove(lot);
            accounts.put(account.id(), new CustodyAccount(account.id(), account.custody(), remainder, Map.of()));
        }
        var account = new SubjectId("custody:carried-decoration");
        accounts.put(account, new CustodyAccount(account, new ResourceCustody.Actor(worker.id()), Map.of(lot, 1), Map.of(), Optional.of(new ActorItemSlot.Pocket(0))));
        var stock = OwnedStockFixtures.fresh(STOCK, new FungibleResourceLedger(ledger.lots(), Map.of(), accounts, Map.of()), Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION)));
        var input = new OwnedProductionDemand.Input(RULES, HOME, stock, f.stores(), List.of(), List.of(), SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife()),
                List.of(station("floweroven", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING)), List.of(worker), Map.of(FoodCatalog.BREAD, 1L), List.of(), 0, new SupplyPlanningWindow(RULES.residentLife().dayTicks()));
        var plan = OwnedProductionDemand.calculate(input);
        assertTrue(plan.chain().stream().anyMatch(value -> value.product().equals(FoodCatalog.BREAD)));
        assertFalse(plan.supply().demands().containsKey(decoration));
        assertEquals(1, stock.resources().totalQuantity(HOME, decoration));
    }

}
