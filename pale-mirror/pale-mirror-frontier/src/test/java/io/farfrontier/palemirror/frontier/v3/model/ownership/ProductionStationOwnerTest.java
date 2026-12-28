package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.persistence.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Material conservation and interrupted attendance; no synthetic native result
 * is used as game evidence. */
class ProductionStationOwnerTest {
    @Test void replenishmentWaitsForStationAcknowledgementAfterStockConsumesTheBoundLot() {
        var f = fixture(); var state = f.station();
        var input = ContainerResourceAccounts.id(state.station().custody(ActorContainerItemOrder.StationPort.INPUT));
        var stock = ResourceStockState.fresh(f.stock().owner(), f.stock().resources().destroy(input, Map.of(WHEAT, 3), Map.of()),
                f.stock().controllers(), f.stock().sources());
        for (long tick = 0; tick < 1000; tick += 10) {
            state = review(f, state, stock, tick, true);
            if (state.pending().isEmpty()) continue;
            var effect = state.pending().orElseThrow();
            var requests = StationDeliveryNeeds.read(RULES, state, stock, List.of(), List.of(), state.station().workerStation(),
                    1000, tick, 0, Map.of("minecraft:wheat", 6)).stream()
                    .map(need -> new CargoDeliveryNeed(need.requester(), need.id(), need.route(), need.payload(), need.priority())).toList();
            stock = stock.apply(effect.cold().orElseThrow());
            if (effect.use() instanceof StationStockUse.Recipe) {
                assertFalse(stock.resources().lots().containsKey(WHEAT));
                assertFalse(state.machine().operation().orElseThrow().transformed());
                assertFalse(requests.isEmpty(), "a nonempty admitted supply can outlive the consumed bound lot");
                var inFlight = StationReplenishmentSchedule.date(RULES, state, stock, 1000, tick, requests, requests);
                assertTrue(inFlight.stream().allMatch(need -> need.timing().isEmpty()), "different publication phases cannot establish a replenishment date");
                assertEquals(requests.stream().map(CargoDeliveryNeed::payload).toList(), inFlight.stream().map(CargoDeliveryNeed::payload).toList(),
                        "advisory timing cannot discard the ordinary supply request");
                state = review(f, state, stock, tick + 1, true);
                assertTrue(state.machine().operation().orElseThrow().transformed());
                var next = new StationSupplyOrder(state.owner(), state.revision() + 1, state.machine().operation().orElseThrow().recipeId(),
                        2, Map.of("minecraft:wheat", 6), Optional.empty(), new SubjectId("lot:after-acknowledgement"));
                state = state.prepared(next).apply(state);
                assertTrue(StationDeliveryNeeds.read(RULES, state, stock, List.of(), List.of(), state.station().workerStation(), 1000, tick + 2)
                        .stream().anyMatch(need -> need.route() instanceof CargoDeliveryNeed.Supply && need.timing().isPresent()),
                        "the next confirmed station state resumes dated supply normally");
                return;
            }
            state = review(f, state, stock, tick + 1, true);
        }
        fail("fixture never reached its real stock transformation");
    }
    @Test void replenishmentDatesUseCurrentWorkAndPortBufferAndDoNotSlideWithReviews() {
        var f = fixture(); var old = f.station().machine().operation().orElseThrow();
        var running = old.withProgress(WorkProgress.pending(320, 0).resume(0, 1000, 320));
        var state = new ProductionStationOwnerState(f.station().owner(), HOME, f.station().station(), f.station().revision(),
                f.station().machine().replace(old, running), f.station().worker(), Optional.empty(), 320);
        // Three of the six wheat in INPUT belong to current work; three already
        // supply the following loaf. The first missing loaf starts at tick640.
        var needs = StationDeliveryNeeds.read(RULES, state, f.stock(), List.of(), List.of(), state.station().workerStation(), 1000, 100,
                0, Map.of("minecraft:wheat", 12));
        var grain = needs.stream().filter(need -> need.payload() instanceof CargoDeliveryNeed.Material material && material.kind().equals("minecraft:wheat")).findFirst().orElseThrow();
        assertEquals(new CargoDeliveryNeed.Material("minecraft:wheat", 9, 3), grain.payload());
        assertEquals(640, grain.timing().orElseThrow().usefulByTick());
        assertEquals(960, grain.timing().orElseThrow().remainderByTick());
        assertEquals(1280, grain.timing().orElseThrow().byTick(9));
        var again = StationDeliveryNeeds.read(RULES, state, f.stock(), List.of(), List.of(), state.station().workerStation(), 1000, 200,
                0, Map.of("minecraft:wheat", 12), needs);
        assertEquals(grain.timing(), again.stream().filter(need -> need.id().equals(grain.id())).findFirst().orElseThrow().timing());
        var paused = running.withProgress(running.progress().orElseThrow().pause(100));
        state = new ProductionStationOwnerState(state.owner(), HOME, state.station(), state.revision() + 1,
                state.machine().replace(running, paused), state.worker(), Optional.empty(), 200);
        var delayed = StationDeliveryNeeds.read(RULES, state, f.stock(), List.of(), List.of(), state.station().workerStation(), 1000, 200,
                0, Map.of("minecraft:wheat", 12), needs);
        assertEquals(grain.timing(), delayed.stream().filter(need -> need.id().equals(grain.id())).findFirst().orElseThrow().timing(),
                "a stalled consumer cannot move an already requested replenishment date into the future");
    }
    @Test void compatibleOutputDoesNotStopTheNextBatchAndBothLotsRemainCollectibleAcrossRecovery() {
        var f = fixture(); var state = f.station(); var stock = f.stock();
        long tick = 0;
        for (; tick < 1000; tick += 10) {
            state = review(f, state, stock, tick, true);
            if (state.pending().isPresent()) stock = stock.apply(state.pending().orElseThrow().cold().orElseThrow());
            state = review(f, state, stock, tick + 1, true);
            if (state.machine().operation().orElseThrow().transformed() && state.pending().isEmpty()) break;
        }
        assertTrue(tick < 1000);
        var old = state.machine().operation().orElseThrow();
        var next = new StationSupplyOrder(state.owner(), state.revision() + 1, old.recipeId(), 2,
                Map.of("minecraft:wheat", 6), Optional.empty(), new SubjectId("lot:successor-bread"));
        state = state.prepared(next).apply(state);
        state = ProductionStationOwnerCodec.snapshot(ProductionStationOwnerCodec.snapshot(state));
        assertTrue(StationSupplyPlanning.ready(RULES, state, stock, List.of(), 1000, tick));
        assertEquals(1, next.readyBatch(RULES.production().require(next.recipe()), stock, state.station(), HOME).orElseThrow().batches(),
                "only the remaining three real wheat count, not the six promised");
        var retained = state;
        assertThrows(IllegalArgumentException.class, () -> retained.prepared(next));
        assertThrows(IllegalArgumentException.class, () -> retained.started(old, retained.worker().orElseThrow(), 1000));
        var occupiedId = ContainerResourceAccounts.id(state.station().custody(ActorContainerItemOrder.StationPort.OUTPUT));
        var occupied = stock.resources().accounts().get(occupiedId);
        for (var kind : List.of(FoodCatalog.BREAD, "minecraft:oak_planks")) {
            var lots = new HashMap<>(stock.resources().lots()); var accounts = new HashMap<>(stock.resources().accounts());
            int count = kind.equals(FoodCatalog.BREAD) ? 64 : 1;
            lots.put(old.outputId(), new ResourceLot(old.outputId(), HOME, kind, count, "fixture-output", List.of()));
            accounts.put(occupiedId, occupied.withQuantities(Map.of(old.outputId(), count), Map.of()));
            var blocked = OwnedStockFixtures.fresh(stock.owner(), new FungibleResourceLedger(lots, stock.resources().claims(), accounts, Map.of()), stock.controllers());
            assertFalse(StationSupplyPlanning.ready(RULES, state, blocked, List.of(), 1000, tick), "full or incompatible output waits without consuming more inputs");
            assertTrue(StationDeliveryNeeds.read(RULES, state, blocked, List.of(), List.of(), state.station().workerStation(), 1000, tick)
                    .stream().filter(need -> need.route() instanceof CargoDeliveryNeed.Collect).anyMatch(CargoDeliveryNeed::unblocksWork),
                    "full or incompatible output really blocks the admitted successor");
        }
        var operation = StationSupplyPlanning.bind(RULES, state, stock, old.orderId());
        state = state.started(operation, state.worker().orElseThrow(), ++tick).apply(state);
        assertEquals(1, stock.resources().totalQuantity(HOME, FoodCatalog.BREAD));
        assertTrue(StationDeliveryNeeds.read(RULES, state, stock, List.of(), List.of(), state.station().workerStation(), 1000, tick)
                .stream().anyMatch(need -> need.route() instanceof CargoDeliveryNeed.Collect), "prior output dispatch survives the new operation");
        for (; tick < 2000; tick += 10) {
            state = review(f, state, stock, tick, true);
            if (state.pending().isPresent()) stock = stock.apply(state.pending().orElseThrow().cold().orElseThrow());
            state = review(f, state, stock, tick + 1, true);
            if (state.machine().operation().orElseThrow().transformed() && state.pending().isEmpty()) break;
        }
        assertTrue(tick < 2000);
        assertEquals(0, stock.resources().totalQuantity(HOME, "minecraft:wheat"));
        assertEquals(2, stock.resources().totalQuantity(HOME, FoodCatalog.BREAD));
        var output = stock.resources().accounts().get(ContainerResourceAccounts.id(state.station().custody(ActorContainerItemOrder.StationPort.OUTPUT)));
        assertEquals(Map.of(old.outputId(), 1, next.output(), 1), output.lotQuantities(), "both exact lineages survive; no warehouse receipt is fabricated");
        assertEquals(stock, ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(stock)));
        var dispatch = StationDeliveryNeeds.read(RULES, state, stock, List.of(), List.of(), state.station().workerStation(), 1000, tick).stream()
                .filter(need -> need.route() instanceof CargoDeliveryNeed.Collect).findFirst().orElseThrow();
        assertEquals(2, ((CargoDeliveryNeed.Material) dispatch.payload()).quantity());
        assertFalse(dispatch.unblocksWork(), "compatible output remains collectible without competing with genuinely blocked inputs");
        var newestCollected = OwnedStockFixtures.fresh(stock.owner(), stock.resources().destroy(output.id(), Map.of(next.output(), 1), Map.of()), stock.controllers());
        var idle = review(f, state, newestCollected, tick + 2, true);
        assertTrue(idle.machine().operation().isEmpty(), "an older lot cannot retain the already collected operation");
        assertEquals(Map.of(old.outputId(), 1), newestCollected.resources().accounts().get(output.id()).lotQuantities());
    }
    @Test void completedOldBatchLeavesOnlyTheUnfilledNeedWithoutAnotherOptimization() {
        var f = fixture(); var state = f.station(); var stock = f.stock();
        var worker = workerProfile();
        var household = SettlementActivityState.fresh(HOUSE, List.of(worker.id()), RULES.residentLife());
        var stores = List.of(f.installed().container());
        var input = new OwnedProductionDemand.Input(RULES, HOME, stock, stores, List.of(), List.of(), household,
                List.of(state), List.of(worker), Map.of(FoodCatalog.BREAD, 2L), List.of(), 0, new SupplyPlanningWindow(24000));
        var proposal = OwnedProductionDemand.calculateDomestic(input, io.farfrontier.palemirror.frontier.v3.model.supply.SourcingMarket.none(),
                Map.of(), OwnedProductionDemand.TimedSupply.EMPTY);
        long tick = 0;
        for (; tick < 1000; tick += 10) {
            state = review(f, state, stock, tick, true);
            if (state.pending().isPresent()) stock = stock.apply(state.pending().orElseThrow().cold().orElseThrow());
            state = review(f, state, stock, tick + 1, true);
            if (state.machine().operation().orElseThrow().transformed() && state.pending().isEmpty()) break;
        }
        assertTrue(state.machine().operation().orElseThrow().transformed());
        assertEquals(1, stock.resources().totalQuantity(HOME, FoodCatalog.BREAD));
        var current = new OwnedProductionDemand.Input(RULES, HOME, stock, stores, List.of(), List.of(), household,
                List.of(state), List.of(worker), Map.of(FoodCatalog.BREAD, 2L), List.of(), tick + 2, new SupplyPlanningWindow(24000));
        var scope = new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionPlanningContinuation();
        var execution = scope.advance(() -> OwnedProductionDemand.projectExecution(current, proposal, Map.of(), OwnedProductionDemand.TimedSupply.EMPTY)).orElseThrow();
        assertEquals(0, scope.progress().uniqueQueries(), "completion must not require another economic calculation");
        assertTrue(execution.demand().workplaces().stream().allMatch(value -> value.releases().isEmpty()),
                "old dates cannot become new delivery promises after reconciliation");
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME),
                new ResidentWorkPermissions(Map.of(ResidentWorkKind.PRODUCTION, Set.of(ACTOR))));
        var plan = SettlementProductionPlanning.choose(RULES, economy, stock, stores, List.of(), List.of(worker), household,
                List.of(state), List.of(), execution, tick + 2);
        var next = plan.steps().stream().filter(step -> step.phase() == SettlementProductionPlan.Phase.SUPPLY)
                .findFirst().orElseThrow().preparation().orElseThrow();
        assertEquals(1, next.batches(), "the completed bread is counted, only the missing loaf is ordered");
        assertNotEquals(state.machine().operation().orElseThrow().outputId(), next.output());
        assertDoesNotThrow(() -> current.stations().getFirst().prepared(next));

        var programme = ProductionExecutionProgramme.open(economy.owner(), 1, tick + 1000, execution.demand());
        var charged = programme.admit(plan, ProductionExecutionProgramme.existing(economy, List.of(state))).orElseThrow();
        assertEquals(0L, charged.remaining().get(BakeryRecipes.BREAD.value()));
        assertEquals(charged, charged.admit(plan, Set.of()).orElseThrow(), "a repeated receipt cannot spend allowance twice");
        var refined = charged.refine(2, tick + 1000, execution.demand());
        assertEquals(charged.charges(), refined.charges(), "a later witness of the same capture retains already admitted work");
        assertEquals(0L, refined.remaining().get(BakeryRecipes.BREAD.value()),
                "removing a completed order from station publications must not mint another loaf's allowance");
        var afterConsumption = OwnedProductionDemand.projectExecution(current, execution.demand(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY,
                refined.remaining());
        assertTrue(afterConsumption.demand().requests().stream().noneMatch(request -> request.recipe().id().equals(BakeryRecipes.BREAD)),
                "the same captured allowance cannot authorize another order after its charged batch disappears");
        var admittedStock = stock.apply(new ResourceAllocationChanged(stock.owner(),
                new OwnerOperationId(economy.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, plan.sequence()), plan));
        var admittedEconomy = new SettlementEconomyEvent.ProductionAdmitted(plan.sequence()).apply(
                new SettlementEconomyEvent.ProductionPlanned(0, plan).apply(economy));
        // The canonical order exists, but its station publication is delayed.
        var duringHandoff = new OwnedProductionDemand.Input(RULES, HOME, admittedStock, stores, List.of(), List.of(), household,
                List.of(state), List.of(worker), Map.of(FoodCatalog.BREAD, 2L), List.of(), tick + 3, new SupplyPlanningWindow(24000));
        var stillPending = OwnedProductionDemand.projectExecution(duringHandoff, execution.demand(), Map.of(), OwnedProductionDemand.TimedSupply.EMPTY, charged.remaining());
        assertTrue(stillPending.continuing().contains(next.output()));
        assertTrue(stillPending.demand().chain().stream().noneMatch(process -> process.product().equals(FoodCatalog.BREAD)));
        var retained = SettlementProductionPlanning.choose(RULES, admittedEconomy, admittedStock, stores, List.of(), List.of(worker), household,
                List.of(state), List.of(), stillPending, tick + 3);
        assertEquals(next, retained.step(state.owner()).orElseThrow().preparation().orElseThrow(),
                "zero remaining allowance must preserve the already authorized order before station staging");
        var completed = new HouseholdProductionJob(f.attendance().authority().current().orElseThrow().request(), state.station(),
                state.machine().operation().orElseThrow(), List.of(), new HouseholdProductionJob.StationOutput(state.machine().operation().orElseThrow().outputId()),
                SettlementActivityState.Stage.ACTIVE, 0, HouseholdProductionJob.Phase.WORK, state.station().workerStation(),
                Optional.empty(), 0, 1, Optional.empty());
        var attended = productionHome(completed);
        var kept = productionStep(f, attended, state, admittedStock, f.attendance().body(), false, tick + 4).orElseThrow();
        var waiting = kept.person().production().orElseThrow();
        assertEquals(SettlementActivityState.Stage.ACTIVE, waiting.stage(), "resource admission must retain the incumbent across delayed station publication");
        assertEquals(Optional.of(next), waiting.awaitingSupply());
        assertEquals(completed.admission(), waiting.admission(), "no release/acquire round trip for a backed successor");
        attended = kept.apply(attended);
        assertTrue(productionStep(f, attended, state, admittedStock, f.attendance().body(), false, tick + 5).isEmpty(),
                "a repeated read before station acknowledgement neither binds lots nor releases the worker");
        assertEquals(SettlementActivityState.Stage.CLEARING,
                productionStep(f, attended, state, stock, f.attendance().body(), false, tick + 6)
                        .orElseThrow().person().production().orElseThrow().stage(), "withdrawal of the exact promise releases attendance");
        assertEquals(SettlementActivityState.Stage.CLEARING,
                productionStep(f, attended, state, admittedStock, f.attendance().body(), true, tick + 6)
                        .orElseThrow().person().production().orElseThrow().stage(), "the publication handoff cannot suppress an available meal");
        var inputPort = ContainerResourceAccounts.id(state.station().custody(ActorContainerItemOrder.StationPort.INPUT));
        var lostGrain = ResourceStockState.fresh(stock.owner(), admittedStock.resources().destroy(inputPort, Map.of(WHEAT, 3), Map.of()),
                stock.controllers(), stock.sources()).apply(new ResourceAllocationChanged(stock.owner(),
                        new OwnerOperationId(economy.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, plan.sequence()), plan));
        assertEquals(SettlementActivityState.Stage.CLEARING,
                productionStep(f, attended, state, lostGrain, f.attendance().body(), false, tick + 6)
                        .orElseThrow().person().production().orElseThrow().stage(), "a still-authorized promise cannot hide lost physical inputs");
        var staged = state.prepared(next).apply(state);
        var bound = productionStep(f, attended, staged, admittedStock, f.attendance().body(), false, tick + 7)
                .orElseThrow().person().production().orElseThrow();
        assertEquals(completed.admission(), bound.admission());
        assertTrue(bound.processing().isPresent(), "actual station acknowledgement resumes the same worker");
        var tired = productionStep(f, attended, staged, admittedStock, f.attendance().body(), true, tick + 7)
                .orElseThrow().person().production().orElseThrow();
        assertEquals(bound.operation(), tired.operation(), "whoever stands at a loaded oven lights it before a meal or bed");
        assertEquals(SettlementActivityState.Stage.ACTIVE, tired.stage());
        assertEquals(next.output(), bound.operation().outputId());
        assertEquals(admittedStock.resources().totalQuantity(HOME, FoodCatalog.BREAD), stock.resources().totalQuantity(HOME, FoodCatalog.BREAD),
                "attendance handoff cannot fabricate the next loaf");
    }
    @Test void exactCompletedPreparationReceiptProvesFullOutputAndExposesPartialBinding() {
        for (int promised : List.of(2, 3)) {
            var f = fixture(); var spec = f.station().station();
            var registration = ((ProductionOutputAuthority.Independent) f.station().machine().outputAuthority()).world();
            var station = ProductionStationOwnerState.fresh(registration, HOME, spec);
            var owner = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME);
            var output = new SubjectId("lot:captured-bread");
            var order = new StationSupplyOrder(station.owner(), 1, BakeryRecipes.BREAD, promised,
                    Map.of("minecraft:wheat", 3 * promised), Optional.empty(), output);
            station = station.prepared(order).apply(station);
            var completion = new ProductionCompletion(station.owner(), order.recipe(), output,
                    Optional.of(order), Optional.empty(), promised, promised, Map.of());
            var step = new SettlementProductionPlan.Step(output, station.owner(), order.recipe(), SettlementProductionPlan.Phase.SUPPLY,
                    spec.custody(ActorContainerItemOrder.StationPort.INPUT), Optional.empty(), order.materials(), Optional.of(order),
                    Map.of(), Optional.empty(), 0, 0, Map.of());
            var admittedPlan = new SettlementProductionPlan(owner, 1, Set.of(), Set.of("minecraft:wheat"), List.of(step), Map.of(), List.of(),
                    new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan(Map.of()), Map.of(),
                    List.of(new SettlementProductionPlan.Allocation(output, true, Map.of(), Map.of())));
            var admitted = f.stock().apply(new ResourceAllocationChanged(f.stock().owner(),
                    new OwnerOperationId(owner, OwnerOperationId.Kind.RESOURCE_ALLOCATE, 1), admittedPlan));
            assertFalse(ProductionExecutionProgramme.needsFreshForecast(List.of(completion), admitted, List.of(station)));
            var operation = StationSupplyPlanning.bind(RULES, station, f.stock(), f.station().machine().operation().orElseThrow().orderId());
            assertEquals(2, operation.outputQuantity());
            station = station.started(operation, f.attendance().authority().current().orElseThrow(), 0).apply(station);
            assertEquals(promised == 3, ProductionExecutionProgramme.needsFreshForecast(List.of(completion), admitted, List.of(station)),
                    "a partial actual bind invalidates excessive captured output, even before withdrawal");
            var stock = f.stock();
            for (long tick = 0; tick < 3000; tick += 10) {
                station = review(f, station, stock, tick, true);
                if (station.pending().isPresent()) stock = stock.apply(station.pending().orElseThrow().cold().orElseThrow());
                station = review(f, station, stock, tick + 1, true);
                if (station.machine().operation().orElseThrow().transformed() && station.pending().isEmpty()) break;
            }
            assertTrue(station.machine().operation().orElseThrow().transformed());
            assertEquals(2, stock.resources().totalQuantity(HOME, FoodCatalog.BREAD));
            var stillAuthorized = stock.apply(new ResourceAllocationChanged(stock.owner(),
                    new OwnerOperationId(owner, OwnerOperationId.Kind.RESOURCE_ALLOCATE, 1), admittedPlan));
            assertEquals(Optional.of(true), stillAuthorized.allocations().currentIntent(order.intent()));
            assertEquals(promised == 3, ProductionExecutionProgramme.needsFreshForecast(List.of(completion), stillAuthorized, List.of()),
                    "the exact receipt also reveals an underfilled preparation before a successor plan replaces it");
            var successor = new SettlementProductionPlan(owner, 1, Set.of(), Set.of("minecraft:wheat"), List.of(), Map.of(), List.of(),
                    new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan(Map.of()), Map.of(), List.of());
            var after = stock.apply(new ResourceAllocationChanged(stock.owner(),
                    new OwnerOperationId(owner, OwnerOperationId.Kind.RESOURCE_ALLOCATE, 1), successor));
            assertEquals(Optional.of(false), after.allocations().currentIntent(order.intent()));
            assertEquals(promised == 3, ProductionExecutionProgramme.needsFreshForecast(List.of(completion), after, List.of()),
                    "a durable exact receipt proves only the actual quantity after the station releases its operation");
            var other = new StationSupplyOrder(order.producer(), 2, order.recipe(), 2, Map.of("minecraft:wheat", 6), Optional.empty(), output);
            var foreign = new ProductionCompletion(other.producer(), other.recipe(), output,
                    Optional.of(other), Optional.empty(), 2, 2, Map.of());
            assertTrue(ProductionExecutionProgramme.needsFreshForecast(List.of(foreign), after, List.of()),
                    "another generation sharing the output identity cannot use this receipt");
        }
    }
    @Test void partialBindingReturnsUnusedAllowanceOnceButMissingWorkAndOldGenerationsDoNot() {
        var f = fixture();
        var prior = f.station(); var spec = prior.station();
        var registration = ((ProductionOutputAuthority.Independent) prior.machine().outputAuthority()).world();
        var station = ProductionStationOwnerState.fresh(registration, HOME, spec);
        var owner = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME);
        var output = new SubjectId("lot:partial-bread");
        var order = new StationSupplyOrder(station.owner(), 1, BakeryRecipes.BREAD, 21,
                Map.of("minecraft:wheat", 63), Optional.empty(), output);
        station = station.prepared(order).apply(station);
        var input = ContainerResourceAccounts.id(spec.custody(ActorContainerItemOrder.StationPort.INPUT));
        var ledger = f.stock().resources();
        var lots = new HashMap<>(ledger.lots());
        lots.put(WHEAT, new ResourceLot(WHEAT, HOME, "minecraft:wheat", 48, "earned", List.of()));
        var accounts = new HashMap<>(ledger.accounts());
        accounts.put(input, new CustodyAccount(input, spec.custody(ActorContainerItemOrder.StationPort.INPUT), Map.of(WHEAT, 48), Map.of()));
        var stock = ResourceStockState.fresh(f.stock().owner(), new FungibleResourceLedger(lots, ledger.claims(), accounts, ledger.bindings()),
                f.stock().controllers(), f.stock().sources());
        var step = new SettlementProductionPlan.Step(output, station.owner(), order.recipe(), SettlementProductionPlan.Phase.SUPPLY,
                spec.custody(ActorContainerItemOrder.StationPort.INPUT), Optional.empty(), order.materials(), Optional.of(order),
                Map.of(), Optional.empty(), 0, 0, Map.of());
        var plan = new SettlementProductionPlan(owner, 1, Set.of(), Set.of("minecraft:wheat"), List.of(step), Map.of(), List.of(),
                new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan(Map.of()), Map.of(),
                List.of(new SettlementProductionPlan.Allocation(output, true, Map.of(), Map.of())));
        var programme = new ProductionExecutionProgramme(owner, 3, 1000, Map.of(BakeryRecipes.BREAD.value(), 21L), Map.of())
                .admit(plan, Set.of()).orElseThrow();
        var operation = StationSupplyPlanning.bind(RULES, station, stock, prior.machine().operation().orElseThrow().orderId());
        assertEquals(16, operation.outputQuantity());
        var running = station.started(operation, f.attendance().authority().current().orElseThrow(), 0).apply(station);
        var bound = programme.observe(List.of(running), RULES.production());
        assertEquals(5L, bound.remaining().get(BakeryRecipes.BREAD.value()));
        assertEquals(bound, bound.admit(plan, Set.of(ProductionExecutionProgramme.OrderId.of(order))).orElseThrow(),
                "a repeated original promise preserves the exact cap and does not refund again");
        assertEquals(bound, bound.observe(List.of(running), RULES.production()));
        assertEquals(bound, bound.observe(List.of(), RULES.production()), "absence must not return consumed or cancelled capacity");
        var stale = new ProductionExecutionProgramme(owner, 3, 1000, programme.limits(),
                Map.of(new ProductionExecutionProgramme.OrderId(station.owner(), 2, output),
                        new ProductionExecutionProgramme.Charge(spec.id(), BakeryRecipes.BREAD.value(), 21, false)));
        assertEquals(stale, stale.observe(List.of(running), RULES.production()), "a different order intent cannot refund allowance");
        var replacement = new ProductionExecutionProgramme(owner, 4, 2000, programme.limits(), Map.of());
        assertEquals(replacement, replacement.observe(List.of(running), RULES.production()), "old work cannot refund a new choice");
        assertTrue(bound.current(3, 999)); assertFalse(bound.current(3, 1000)); assertFalse(bound.current(4, 999));
    }
    @Test void knownOrderCannotChangeItsBatchCapEvenWhenCanonicalWorkAlreadyExists() {
        var f = fixture();
        var station = f.station();
        var owner = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME);
        var output = new SubjectId("lot:allowance-repeat");
        for (int chargedBatches : List.of(1, 2)) {
            var id = new ProductionExecutionProgramme.OrderId(station.owner(), 2, output);
            var programme = new ProductionExecutionProgramme(owner, 1, 1000, Map.of(BakeryRecipes.BREAD.value(), 4L),
                    Map.of(id, new ProductionExecutionProgramme.Charge(station.station().id(), BakeryRecipes.BREAD.value(), chargedBatches, false)));
            for (int batches : List.of(1, 2)) {
                var order = new StationSupplyOrder(station.owner(), 2, BakeryRecipes.BREAD, batches,
                        Map.of("minecraft:wheat", 3 * batches), Optional.empty(), output);
                var step = new SettlementProductionPlan.Step(output, station.owner(), order.recipe(), SettlementProductionPlan.Phase.SUPPLY,
                        station.station().custody(ActorContainerItemOrder.StationPort.INPUT), Optional.empty(), order.materials(), Optional.of(order),
                        Map.of(), Optional.empty(), 0, 0, Map.of());
                var plan = new SettlementProductionPlan(owner, 1, Set.of(), Set.of("minecraft:wheat"), List.of(step), Map.of(), List.of(),
                        new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan(Map.of()), Map.of(),
                        List.of(new SettlementProductionPlan.Allocation(output, true, Map.of(), Map.of())));
                for (var existing : List.of(Set.<ProductionExecutionProgramme.OrderId>of(), Set.of(id))) {
                    var result = programme.admit(plan, existing);
                    if (chargedBatches == batches) assertEquals(Optional.of(programme), result);
                    else assertTrue(result.isEmpty(), "a reused key cannot change its previously charged cap");
                }
            }
        }
    }
    @Test void repeatedRepairOfTheSameItemIsANewOrderAndCannotReuseSpentAllowance() {
        var f = repairFixture(); var station = f.world().station(); var target = f.target().item();
        var recipe = f.complete().recipeId();
        var order = new StationSupplyOrder(station.owner(), 2, recipe, 1, Map.of("minecraft:cobblestone", 1), Optional.of(target), target.id());
        var step = new SettlementProductionPlan.Step(order.output(), station.owner(), recipe, SettlementProductionPlan.Phase.SUPPLY,
                station.station().custody(ActorContainerItemOrder.StationPort.INPUT), Optional.empty(), order.materials(), Optional.of(order),
                Map.of(), Optional.empty(), 0, 0, Map.of());
        var owner = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME);
        var plan = new SettlementProductionPlan(owner, 1, Set.of(), Set.of("minecraft:cobblestone"), List.of(step), Map.of(), List.of(),
                new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan(Map.of()), Map.of(),
                List.of(new SettlementProductionPlan.Allocation(order.output(), true, Map.of(), Map.of())));
        var previous = new ProductionExecutionProgramme.OrderId(station.owner(), 1, target.id());
        var programme = new ProductionExecutionProgramme(owner, 1, 1000, Map.of(recipe.value(), 1L),
                Map.of(previous, new ProductionExecutionProgramme.Charge(station.station().id(), recipe.value(), 1, false)));
        assertTrue(programme.admit(plan, Set.of(previous)).isEmpty(), "same item identity does not make a later repair free");
        assertEquals(programme, programme.observe(List.of(station), RULES.production()), "repair has no partial-batch refund");
    }
    @Test void completedAttendanceReleasesAtWorkplaceWithoutAnEmptyReturnJourney() {
        var f = fixture(); var machine = f.station(); var stock = f.stock();
        for (long tick = 0; tick < 1000; tick += 10) {
            machine = review(f, machine, stock, tick, true);
            if (machine.pending().isPresent()) stock = stock.apply(machine.pending().orElseThrow().cold().orElseThrow());
            machine = review(f, machine, stock, tick + 1, true);
            if (machine.machine().operation().orElseThrow().transformed() && machine.pending().isEmpty()) break;
        }
        assertTrue(machine.machine().operation().orElseThrow().transformed());
        var original = new SurfaceAnchor(new BlockPosition(100, 64, 0));
        var job = new HouseholdProductionJob(f.station().worker().orElseThrow().request(), f.station().station(),
                f.station().machine().operation().orElseThrow(), List.of(), new HouseholdProductionJob.StationOutput(machine.machine().operation().orElseThrow().outputId()),
                SettlementActivityState.Stage.ACTIVE, 0, HouseholdProductionJob.Phase.WORK, original, Optional.empty(), 0, 1, Optional.empty());
        var person = new SettlementActivityState.Person(ResidentNutrition.nourishedAtTick(0, RULES.residentLife()), ResidentStarvation.NONE, Optional.empty(), 0, Optional.of(job));
        var home = new SettlementActivityState(HOUSE, 0, Map.of(ACTOR, person), Optional.empty());
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME),
                new ResidentWorkPermissions(Map.of(ResidentWorkKind.PRODUCTION, Set.of(ACTOR))));
        var body = f.attendance().body();
        var actor = new ResourceStockColdChange.Actor(body, new ActorBodyTravel.Vacancy(body.body().owner(), ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
        var unfinished = new SettlementProductionReview.Input(person, f.attendance().authority(), body, f.stock(), economy, Optional.of(f.station()),
                Optional.empty(), Optional.empty(), Optional.of(actor), Optional.empty(), Optional.empty(), Optional.empty(), false, 1001);
        assertTrue(SettlementProductionReview.review(home, unfinished).isEmpty(), "unfinished work retains the worker");
        for (long tick = 1002; tick < 1004; tick++) {
            var input = new SettlementProductionReview.Input(home.people().get(ACTOR), f.attendance().authority(), body, stock, economy, Optional.of(machine),
                    Optional.empty(), Optional.empty(), Optional.of(actor), Optional.empty(), Optional.empty(), Optional.empty(), false, tick);
            home = SettlementProductionReview.review(home, input).orElseThrow().apply(home);
            home = SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(home));
        }
        var released = home.people().get(ACTOR).production().orElseThrow();
        assertEquals(SettlementActivityState.Stage.RELEASING, released.stage(), "completed attendance does not wait for a trip back to its old hiring position");
        assertEquals(body.body().location().supportingSurface(), released.target());
        assertEquals(f.attendance().authority().current().orElseThrow().execution(), released.release().orElseThrow().execution());
        assertEquals(1, stock.resources().totalQuantity(HOME, FoodCatalog.BREAD), "releasing attendance cannot collect or consume the independent output");
        assertEquals(original, job.clearing(1004).target(), "ordinary cleanup still retains the original return destination");
    }
    @Test void rejectedUnstartedAttendanceReleasesWorkerButRetainsStationOrder() {
        var f = fixture(); var station = promisedStation(f, 2); var origin = SurfaceAnchor.at(100, 64, 0);
        var authority = f.attendance().authority(); var order = station.supply().orElseThrow();
        var job = HouseholdProductionJob.approaching(authority.current().orElseThrow().request(), station.station(), order, origin, 0)
                .active(HouseholdProductionJob.Phase.WORK, 0, 1);
        var home = productionHome(job);
        var body = new ActorBodyOwnerState(new ActorBodyState(f.attendance().body().body().owner(),
                ActorLocation.standingOn(origin, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME), new ResidentWorkPermissions(Map.of(ResidentWorkKind.PRODUCTION, Set.of(ACTOR))));
        var refusal = new ActivityRouteRefusal(authority.current().orElseThrow(), job.movementOrder(), origin,
                io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.NO_PATH);
        var input = new SettlementProductionReview.Input(home.people().get(ACTOR), authority, body, f.stock(), economy, Optional.of(station),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, 10, Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.of(new SettlementProductionReview.AttendancePlan(RULES, false, List.of())),
                Optional.of(new SettlementProductionReview.ApproachRecovery(refusal, Optional.empty())));
        var next = SettlementProductionReview.review(home, input).orElseThrow().apply(home);
        next = SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(next));
        assertEquals(SettlementActivityState.Stage.RELEASING, next.people().get(ACTOR).production().orElseThrow().stage());
        assertEquals(Optional.of(order), station.supply());
        assertTrue(station.machine().operation().isEmpty());
        assertEquals(authority.current().orElseThrow().execution(), next.people().get(ACTOR).production().orElseThrow().release().orElseThrow().execution());
        assertTrue(SettlementProductionReview.review(next, input).isEmpty());
    }
    @Test void appointmentRequiresSupplyAndReleasesIfItRunsOutBeforeArrival() {
        var f = fixture(); var station = promisedStation(f, 2);
        var order = station.supply().orElseThrow();
        var origin = new SurfaceAnchor(new BlockPosition(100, 64, 0));
        var appointment = HouseholdProductionJob.approaching(f.attendance().authority().current().orElseThrow().request(), station.station(), order, origin, 0);
        var home = productionHome(appointment);
        var empty = ResourceStockState.fresh(f.stock().owner(), FungibleResourceLedger.empty(), f.stock().controllers(), f.stock().sources());
        var far = new ActorBodyOwnerState(new ActorBodyState(f.attendance().body().body().owner(),
                ActorLocation.standingOn(origin, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
        assertEquals(0, StationSupplyPlanning.workerTarget(RULES, List.of(station), empty, List.of(), List.of(workerProfile()), Set.of(), 0, 1),
                "an order awaiting deliveries cannot retain a worker slot");
        assertEquals(1, StationSupplyPlanning.workerTarget(RULES, List.of(station), f.stock(), List.of(), List.of(workerProfile()), Set.of(), 0, 1));
        home = productionStep(f, home, station, empty, far, false, 1).orElseThrow().apply(home);
        home = SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(home));
        assertTrue(home.people().get(ACTOR).production().orElseThrow().processing().isEmpty());
        assertEquals(station.station().workerStation(), home.people().get(ACTOR).production().orElseThrow().target());
        assertEquals(SettlementActivityState.Stage.CLEARING,
                productionStep(f, home, station, empty, f.attendance().body(), false, 2).orElseThrow().person().production().orElseThrow().stage(),
                "arrival with no usable supply releases the appointment");
        assertTrue(productionStep(f, home, station, f.stock(), far, false, 3).isEmpty(), "supplied INPUT cannot replace physical arrival");
        var fresh = new SubjectId("lot:new-arrival");
        var input = ContainerResourceAccounts.id(station.station().custody(ActorContainerItemOrder.StationPort.INPUT));
        var lots = new HashMap<>(f.stock().resources().lots()); lots.remove(WHEAT); lots.put(fresh, new ResourceLot(fresh, HOME, "minecraft:wheat", 3, "current-delivery", List.of()));
        var accounts = new HashMap<>(f.stock().resources().accounts());
        accounts.put(input, new CustodyAccount(input, station.station().custody(ActorContainerItemOrder.StationPort.INPUT), Map.of(fresh, 3), Map.of()));
        var delivered = ResourceStockState.fresh(f.stock().owner(), new FungibleResourceLedger(lots, Map.of(), accounts, Map.of()), f.stock().controllers(), f.stock().sources());
        home = productionStep(f, home, station, delivered, f.attendance().body(), false, 4).orElseThrow().apply(home);
        var bound = home.people().get(ACTOR).production().orElseThrow();
        assertTrue(bound.awaitingSupply().isEmpty()); assertEquals(1, bound.operation().outputQuantity());
        assertEquals(Map.of(fresh, 3), bound.operation().inputCustody().materials().orElseThrow().lots());
        assertEquals(appointment.admission(), bound.admission());
        assertTrue(station.machine().operation().isEmpty(), "binding a job is not a station Start or a material effect");
    }
    @Test void loadedSupplyAllowsApproachWithoutManufacturingAndItsLossReleasesTheSameAppointment() {
        var f = fixture(); var station = promisedStation(f, 1);
        var courier = new SubjectId("resident:courier");
        var stock = carryingWheat(f, courier);
        var delivery = loadedWheat(station, courier);
        var loaded = List.of(new StationSupplyPlanning.Delivery(delivery, 200));
        var beforePublication = new ProductionStationOwnerState(station.owner(), HOME, station.station(), station.revision(),
                station.machine(), Optional.empty(), Optional.empty(), Long.MAX_VALUE);
        assertEquals(200, StationSupplyPlanning.approachOrderAt(RULES, beforePublication, stock, List.of(), 1000, 1,
                List.of(), loaded, station.supply().orElseThrow()).orElseThrow());
        assertFalse(StationSupplyPlanning.readyForOrder(RULES, beforePublication, stock, List.of(), 1000, 1,
                List.of(), station.supply().orElseThrow()));
        assertTrue(StationSupplyPlanning.approachReadyAt(RULES, beforePublication, stock, List.of(), 1000, 1,
                List.of(), loaded).isEmpty(), "only an existing appointment can bridge station publication");
        assertFalse(StationSupplyPlanning.ready(RULES, station, stock, List.of(), 1000, 1));
        assertEquals(200, StationSupplyPlanning.approachReadyAt(RULES, station, stock, List.of(), 1000, 1, List.of(), loaded).orElseThrow());
        assertTrue(StationSupplyPlanning.approachReadyAt(RULES, station, stock, List.of(), 1000, 1, List.of(), List.of()).isEmpty(),
                "an order or allocation without a loaded body does not staff a baker");
        var job = HouseholdProductionJob.approaching(f.attendance().authority().current().orElseThrow().request(), station.station(),
                station.supply().orElseThrow(), station.station().workerStation(), 0).active(HouseholdProductionJob.Phase.WORK, 0, 1);
        var home = productionHome(job);
        assertTrue(productionStep(f, home, station, stock, f.attendance().body(), false, 2, loaded).isEmpty(),
                "the waiting baker cannot bind or create bread before the actual delivery");
        assertEquals(0, stock.resources().totalQuantity(HOME, FoodCatalog.BREAD));
        long late = StationSupplyPlanning.approachWaitTicks(RULES, BakeryRecipes.BREAD) + 100;
        assertTrue(productionStep(f, home, station, stock, f.attendance().body(), false, late,
                List.of(new StationSupplyPlanning.Delivery(delivery, late + 50))).isEmpty(),
                "a long approach cannot expire a still-backed arriving supply by the job's acquisition age");
        var lost = productionStep(f, home, station, stock, f.attendance().body(), false, 3, List.of()).orElseThrow().person().production().orElseThrow();
        assertEquals(SettlementActivityState.Stage.CLEARING, lost.stage());
        assertEquals(job.admission(), lost.admission(), "backing loss releases the retained activity, not a second job");
        var output = station.station().custody(ActorContainerItemOrder.StationPort.OUTPUT);
        var full = stock.resources().issue(new ResourceLot(new SubjectId("lot:blocked-output"), HOME, FoodCatalog.BREAD, 64, "full", List.of()),
                new CustodyAccount(ContainerResourceAccounts.id(output), output, Map.of(new SubjectId("lot:blocked-output"), 64), Map.of()));
        assertTrue(StationSupplyPlanning.approachReadyAt(RULES, station,
                ResourceStockState.fresh(stock.owner(), full, stock.controllers(), stock.sources()), List.of(), 1000, 1, List.of(), loaded).isEmpty());
    }
    @Test void futureSupplyCannotSpendHeatThatExpiresWhileTheCourierTravels() {
        var f = fixture(); var station = promisedStation(f, 1); var courier = new SubjectId("resident:courier");
        var stock = carryingWheat(f, courier);
        var fuelPort = ContainerResourceAccounts.id(station.station().custody(ActorContainerItemOrder.StationPort.FUEL));
        stock = ResourceStockState.fresh(stock.owner(), stock.resources().destroy(fuelPort, Map.of(COAL, 2), Map.of()), stock.controllers(), stock.sources());
        long required = ProductionFuelPolicy.batchBurnTicks(RULES.workCatalog(), RULES.production().require(BakeryRecipes.BREAD), 1000);
        var fuel = RULES.production().requireFuel("minecraft:coal");
        assertTrue(fuel.burnTicks() - 1 >= required);
        var burning = station.machine().ignited(fuel, 0);
        station = new ProductionStationOwnerState(station.owner(), HOME, station.station(), station.revision(), burning,
                Optional.empty(), Optional.empty(), station.nextReviewTick(), station.supply());
        assertTrue(StationSupplyPlanning.approachReadyAt(RULES, station, stock, List.of(), 1000, 1, List.of(),
                List.of(new StationSupplyPlanning.Delivery(loadedWheat(station, courier), fuel.burnTicks() + 1))).isEmpty(),
                "an in-flight ingredient does not preserve today's finite combustion");
    }
    private static ResourceStockState carryingWheat(Fixture f, SubjectId courier) {
        var input = f.station().station().custody(ActorContainerItemOrder.StationPort.INPUT);
        var resources = f.stock().resources(); var accounts = new HashMap<>(resources.accounts());
        var old = accounts.remove(ContainerResourceAccounts.id(input));
        var custody = new ResourceCustody.Actor(courier);
        accounts.put(new SubjectId("account:loaded-wheat"), new CustodyAccount(new SubjectId("account:loaded-wheat"), custody, old.lotQuantities(), Map.of(), Optional.of(new ActorItemSlot.Pocket(0))));
        return ResourceStockState.fresh(f.stock().owner(), new FungibleResourceLedger(resources.lots(), Map.of(), accounts, Map.of()), f.stock().controllers(), f.stock().sources());
    }
    private static LogisticsJob loadedWheat(ProductionStationOwnerState station, SubjectId courier) {
        var log = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.LOGISTICS, HOME);
        var id = new SubjectId("delivery:loaded-wheat");
        var request = new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.ACTOR_EXECUTION, courier),
                new OwnerOperationId(log, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.COURIER, id, ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.COURIER).interruption()),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var from = station.station().custody(ActorContainerItemOrder.StationPort.INPUT); var carried = new ResourceCustody.Actor(courier);
        var carrying = new SubjectId("account:loaded-wheat"); var slot = new ActorItemSlot.Pocket(0);
        var take = new ActorContainerItemOrder(id, courier, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(ContainerResourceAccounts.id(from), from, carrying, carried, Optional.empty(), "minecraft:wheat", Map.of(WHEAT, 6)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(station.station(), ActorContainerItemOrder.StationPort.INPUT), station.station().workerStation(), slot, 2, 1);
        var place = new ActorContainerItemOrder(id, courier, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(carrying, carried, ContainerResourceAccounts.id(from), from, Optional.empty(), "minecraft:wheat", Map.of(WHEAT, 6)),
                take.containerEndpoint(), take.station(), slot, 4, 1);
        return new LogisticsJob(request, station.owner(), id, new LogisticsJob.Materials(new CargoTrip(take, place)), LogisticsJob.Phase.TO_DESTINATION,
                station.station().workerStation(), Optional.empty(), 1, Optional.of(new EconomicResourceUse(station.supply().orElseThrow().output(), station.owner(), from, "minecraft:wheat")));
    }
    @Test void cancelledAppointmentReleasesAndCompletedWorkKeepsOnlyAUsableSuccessor() {
        var f = fixture(); var next = promisedStation(f, 1);
        var job = HouseholdProductionJob.approaching(f.attendance().authority().current().orElseThrow().request(), next.station(), next.supply().orElseThrow(), next.station().workerStation(), 0)
                .active(HouseholdProductionJob.Phase.WORK, 0, 1);
        var empty = new ProductionStationOwnerState(next.owner(), HOME, next.station(), next.revision(), next.machine(), Optional.empty(), Optional.empty(), Long.MAX_VALUE);
        var cancelled = productionStep(f, productionHome(job), empty, f.stock(), f.attendance().body(), false, 2).orElseThrow().person().production().orElseThrow();
        assertEquals(SettlementActivityState.Stage.CLEARING, cancelled.stage());
        var active = new HouseholdProductionJob(job.admission(), next.station(), f.station().machine().operation().orElseThrow(), List.of(),
                new HouseholdProductionJob.StationOutput(f.station().machine().operation().orElseThrow().outputId()), SettlementActivityState.Stage.ACTIVE, 0,
                HouseholdProductionJob.Phase.WORK, next.station().workerStation(), Optional.empty(), 0, 1, Optional.empty());
        var waiting = active.waitingForOrder(10); var home = productionHome(waiting);
        var continued = productionStep(f, home, next, f.stock(), f.attendance().body(), false, 12).orElseThrow().person().production().orElseThrow();
        assertEquals(active.admission(), continued.admission()); assertTrue(continued.awaitingSupply().isPresent());
        var night = productionStep(f, home, next, f.stock(), f.attendance().body(), false, 17043).orElseThrow().person().production().orElseThrow();
        assertEquals(active.admission(), night.admission());
        assertTrue(night.awaitingSupply().isPresent());
        var fedBoundary = productionStep(f, home, next, f.stock(), f.attendance().body(), true, 13).orElseThrow().person().production().orElseThrow();
        assertEquals(SettlementActivityState.Stage.CLEARING, fedBoundary.stage(), "an executable meal must be reachable between batches");
        var unstocked = ResourceStockState.fresh(f.stock().owner(), FungibleResourceLedger.empty(), f.stock().controllers(), f.stock().sources());
        assertEquals(SettlementActivityState.Stage.CLEARING, productionStep(f, home, next, unstocked, f.attendance().body(), false, 14)
                .orElseThrow().person().production().orElseThrow().stage(), "a successor awaiting input cannot retain an idle appointment");
        var noWork = productionStep(f, home, empty, f.stock(), f.attendance().body(), false, 14).orElseThrow().person().production().orElseThrow();
        assertEquals(SettlementActivityState.Stage.CLEARING, noWork.stage(), "no indefinite worker hold after preparation ends with no order");
    }
    @Test void anApproachingWorkerAndItsStationCountTheSamePromiseOnce() {
        var f = fixture(); var station = promisedStation(f, 2); var worker = workerProfile();
        var appointment = HouseholdProductionJob.approaching(f.attendance().authority().current().orElseThrow().request(), station.station(), station.supply().orElseThrow(), station.station().workerStation(), 0);
        var unassigned = SettlementActivityState.fresh(HOUSE, List.of(ACTOR), RULES.residentLife());
        java.util.function.Function<SettlementActivityState, OwnedProductionDemand.Result> assess = home -> OwnedProductionDemand.calculate(new OwnedProductionDemand.Input(
                RULES, HOME, f.stock(), List.of(), List.of(), List.of(), home, List.of(station), List.of(worker), Map.of(FoodCatalog.BREAD, 10L), List.of(), 0, new SupplyPlanningWindow(24000)));
        var baseline = assess.apply(unassigned).supply().require(FoodCatalog.BREAD);
        assertEquals(baseline, assess.apply(productionHome(appointment)).supply().require(FoodCatalog.BREAD));
        var bound = appointment.active(HouseholdProductionJob.Phase.WORK, 0, 1).supplied(StationSupplyPlanning.bind(RULES, station, f.stock(), appointment.admission().successor().activityOwnerId()), 2);
        assertEquals(baseline, assess.apply(productionHome(bound)).supply().require(FoodCatalog.BREAD), "pending Start and station supply cannot promise the same bread twice");
    }
    private static ResidentProfile workerProfile() {
        var bootstrap = FrontierBootstrapper.create(new WorldId("test:appointment-profile"), 140);
        var template = HumanPopulation.initialProfile(bootstrap, bootstrap.settlements().getFirst().residents().getFirst(), 0);
        return new ResidentProfile(ACTOR, new SubjectId("household:appointment"), HOME, template.role(), template.name(), template.birthTick(), template.skills(),
                template.capabilities(), template.characteristics(), template.combatStyle(), template.combatProfile());
    }
    private static ProductionStationOwnerState promisedStation(Fixture f, int batches) {
        var station = f.station(); var machine = ProductionStations.Machine.installed(station.station().id()).assignOutput((ProductionOutputAuthority.Independent) station.machine().outputAuthority());
        var order = new StationSupplyOrder(station.owner(), 1, BakeryRecipes.BREAD, batches, Map.of("minecraft:wheat", 3 * batches), Optional.empty(), new SubjectId("lot:appointed-bread"));
        return new ProductionStationOwnerState(station.owner(), HOME, station.station(), 1, machine, Optional.empty(), Optional.empty(), Long.MAX_VALUE, Optional.of(order));
    }
    private static SettlementActivityState productionHome(HouseholdProductionJob job) {
        return new SettlementActivityState(HOUSE, 0, Map.of(ACTOR, new SettlementActivityState.Person(ResidentNutrition.nourishedAtTick(0, RULES.residentLife()), ResidentStarvation.NONE, Optional.empty(), 0, Optional.of(job))), Optional.empty());
    }
    private static Optional<SettlementActivityState.Changed> productionStep(Fixture f, SettlementActivityState home, ProductionStationOwnerState station, ResourceStockState stock,
            ActorBodyOwnerState body, boolean meal, long tick) {
        return productionStep(f, home, station, stock, body, meal, tick, List.of());
    }
    private static Optional<SettlementActivityState.Changed> productionStep(Fixture f, SettlementActivityState home, ProductionStationOwnerState station, ResourceStockState stock,
            ActorBodyOwnerState body, boolean meal, long tick, List<StationSupplyPlanning.Delivery> approaching) {
        return productionStep(f, home, station, stock, body, meal, tick, approaching, Optional.empty());
    }
    private static Optional<SettlementActivityState.Changed> productionStep(Fixture f, SettlementActivityState home, ProductionStationOwnerState station, ResourceStockState stock,
            ActorBodyOwnerState body, boolean meal, long tick, List<StationSupplyPlanning.Delivery> approaching, Optional<ExactEquipmentState> equipment) {
        return productionStep(f, home, station, stock, body, meal, tick, approaching, equipment, Optional.empty(), Optional.empty());
    }
    private static Optional<SettlementActivityState.Changed> productionStep(Fixture f, SettlementActivityState home, ProductionStationOwnerState station, ResourceStockState stock,
            ActorBodyOwnerState body, boolean meal, long tick, List<StationSupplyPlanning.Delivery> approaching, Optional<ExactEquipmentState> equipment,
            Optional<ExactEquipmentChange> action, Optional<ExactEquipmentChange> rejected) {
        var old = f.attendance().authority();
        var authority = new ResidentAuthorityState(old.owner(), old.death(), old.acceptedSequences(), old.permittedActivities(), old.generation(), old.current(), old.continuations(),
                old.pending(), old.lastCompleted(), Optional.of(workerProfile()));
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME), new ResidentWorkPermissions(Map.of(ResidentWorkKind.PRODUCTION, Set.of(ACTOR))));
        var actor = new ResourceStockColdChange.Actor(body, new ActorBodyTravel.Vacancy(body.body().owner(), ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
        return SettlementProductionReview.review(home, new SettlementProductionReview.Input(home.people().get(ACTOR), authority, body, stock, economy, Optional.of(station),
                Optional.empty(), Optional.empty(), Optional.of(actor), Optional.empty(), Optional.empty(), Optional.empty(), false, tick, Optional.empty(),
                equipment, action, rejected, Optional.of(new SettlementProductionReview.AttendancePlan(RULES, meal, List.of(), approaching))));
    }
    @Test void anUnpoweredBatchWritesOneWaitAndResumesOnCurrentFuel() {
        var f = fixture();
        var fuel = ContainerResourceAccounts.id(f.station().station().custody(ActorContainerItemOrder.StationPort.FUEL));
        var emptyFuel = f.stock().resources().destroy(fuel, Map.of(COAL, 2), Map.of());
        var dry = ResourceStockState.fresh(f.stock().owner(), emptyFuel, f.stock().controllers(), f.stock().sources());
        var waiting = review(f, f.station(), dry, 1, true);
        assertEquals(Long.MAX_VALUE, waiting.nextReviewTick());
        assertSame(waiting, review(f, waiting, dry, 2000, true), "an unchanged fuel wait writes no event");
        assertSame(waiting, review(f, waiting, dry, 2020, false));

        var stocked = review(f, waiting, f.stock(), 2040, false);
        assertTrue(stocked.pending().isEmpty(), "fuel arrival cannot certify physical attendance");
        var absent = ProductionStationReview.decide(waiting, f.stock(), Optional.empty(), f.installed(), RULES.production(), RULES.workCatalog(), RULES.tools(), 2040, Optional.empty());
        assertEquals(Set.of(ProductionStationReview.Reason.ATTENDANCE), absent.gate().reasons());
        assertTrue(absent.gate().deadline().isEmpty(), "physical contact rechecks belong to the native adapter, not an absent worker's work clock");
        assertEquals(Long.MAX_VALUE, stocked.nextReviewTick());
        var puttingInFuel = review(f, stocked, f.stock(), 2060, true);
        var effect = puttingInFuel.pending().orElseThrow();
        assertInstanceOf(StationStockUse.Fuel.class, effect.use());
        var resumed = review(f, puttingInFuel, f.stock().apply(effect.cold().orElseThrow()), 2062, true);
        assertTrue(resumed.machine().operation().orElseThrow().progress().orElseThrow().running());
        assertTrue(resumed.machine().burnRemaining(2062) > 0);
    }

    @Test void aFuelPublicationWaitStillCancelsWhenItsWorkerReleasesTheActivity() {
        var f = fixture();
        var fuel = ContainerResourceAccounts.id(f.station().station().custody(ActorContainerItemOrder.StationPort.FUEL));
        var stock = ResourceStockState.fresh(f.stock().owner(), f.stock().resources().destroy(fuel, Map.of(COAL, 2), Map.of()), f.stock().controllers(), f.stock().sources());
        var waiting = review(f, f.station(), stock, 1, true);
        var authority = f.attendance().authority(); var execution = authority.current().orElseThrow().execution();
        var release = new ResidentAuthorityChange.Release(authority.owner(), new OwnerOperationId(HOUSE, OwnerOperationId.Kind.ACTIVITY_RELEASE, 2), authority.generation(), execution);
        authority = authority.opened(release).checkpointed(new ResidentAuthorityChange.Checkpoint(release, ResidentAuthorityChange.Party.ACTIVITY, HOUSE))
                .checkpointed(new ResidentAuthorityChange.Checkpoint(release, ResidentAuthorityChange.Party.PHYSICAL, f.attendance().body().body().owner())).completed();
        var cancelled = ProductionStationReview.decide(waiting, stock, Optional.of(new ProductionStationReview.Attendance(authority, f.attendance().body(), false, 1000)),
                f.installed(), RULES.production(), RULES.workCatalog(), RULES.tools(), 100, Optional.empty());
        var next = cancelled.change().orElseThrow().apply(waiting);
        assertTrue(next.machine().operation().isEmpty()); assertTrue(next.worker().isEmpty()); assertTrue(next.pending().isEmpty());
        assertEquals(Set.of(ProductionStationReview.Reason.IDLE), cancelled.gate().reasons());
        assertEquals(6, stock.resources().totalQuantity(HOME, "minecraft:wheat"));
    }

    @Test void completedWorkWaitsForActualOutputRoomWithoutPollingOrSpendingInputs() {
        var f = fixture(); var old = f.station().machine().operation().orElseThrow();
        long doneAt = RULES.workCatalog().require(FoodCatalog.BREAD, WorkOperation.PRODUCE).workUnits();
        var complete = old.withProgress(WorkProgress.pending(doneAt, 0).resume(0, 1000, doneAt).pause(doneAt));
        var state = new ProductionStationOwnerState(f.station().owner(), HOME, f.station().station(), f.station().revision(),
                f.station().machine().replace(old, complete), f.station().worker(), Optional.empty(), doneAt);
        var output = ContainerResourceAccounts.id(state.station().custody(ActorContainerItemOrder.StationPort.OUTPUT));
        var prior = new SubjectId("lot:prior-bread");
        var lots = new HashMap<>(f.stock().resources().lots());
        lots.put(prior, new ResourceLot(prior, HOME, FoodCatalog.BREAD, 64, "previous-batch", List.of()));
        var accounts = new HashMap<>(f.stock().resources().accounts());
        accounts.put(output, new CustodyAccount(output, state.station().custody(ActorContainerItemOrder.StationPort.OUTPUT), Map.of(prior, 64), Map.of()));
        var full = ResourceStockState.fresh(f.stock().owner(), new FungibleResourceLedger(lots, Map.of(), accounts, Map.of()), f.stock().controllers(), f.stock().sources());
        var decision = ProductionStationReview.decide(state, full, Optional.of(f.attendance()), f.installed(), RULES.production(), RULES.workCatalog(), RULES.tools(), doneAt, Optional.empty());
        assertEquals(Set.of(ProductionStationReview.Reason.OUTPUT_SPACE), decision.gate().reasons());
        assertTrue(decision.gate().deadline().isEmpty());
        state = decision.change().orElseThrow().apply(state);
        assertEquals(Long.MAX_VALUE, state.nextReviewTick());
        assertTrue(state.pending().isEmpty());
        assertSame(state, review(f, state, full, doneAt + 10_000, true), "unchanged output room must not persist clock polling");
        assertEquals(6, full.resources().totalQuantity(HOME, "minecraft:wheat"));
        var room = ResourceStockState.fresh(full.owner(), full.resources().destroy(output, Map.of(prior, 1), Map.of()), full.controllers(), full.sources());
        var admitted = review(f, state, room, doneAt + 10_001, true);
        var effect = admitted.pending().orElseThrow().cold().orElseThrow();
        assertInstanceOf(StationStockUse.Recipe.class, effect.use());
        var applied = room.apply(effect);
        assertSame(applied, applied.apply(effect));
        assertEquals(64, applied.resources().totalQuantity(HOME, FoodCatalog.BREAD));
        assertEquals(3, applied.resources().totalQuantity(HOME, "minecraft:wheat"));
        var finished = review(f, admitted, applied, doneAt + 10_002, true);
        assertTrue(finished.machine().operation().orElseThrow().transformed());
        assertSame(finished, review(f, finished, applied, doneAt + 20_000, true));
    }

    @Test void attendanceRenewalToleratesAnAsyncRoundTripWithoutPayingAfterAbsence() {
        var f = fixture(); var state = f.station(); var stock = f.stock();
        long started = -1, finished = -1;
        for (long tick = 0; tick < 1000;) {
            state = review(f, state, stock, tick, true);
            if (state.pending().isPresent()) {
                var effect = state.pending().orElseThrow();
                if (effect.use() instanceof StationStockUse.Recipe) { finished = tick; break; }
                stock = stock.apply(effect.cold().orElseThrow());
                state = review(f, state, stock, ++tick, true);
            }
            var clock = state.machine().operation().orElseThrow().progress().orElseThrow();
            if (clock.running() && started < 0) started = tick;
            if (clock.running() && clock.requiredMilliWork() - clock.completedMilliWork() > 20_000)
                assertTrue(state.nextReviewTick() < clock.activeUntilTick(), "request renewal before the sampled presence expires");
            tick = Math.max(tick + 1, state.nextReviewTick() + 3); // observed actor/persistence round trip
        }
        assertTrue(finished > started);
        assertTrue(finished - started <= 325, "320 units of continuous labour must not grow with each lease round trip");
        var igniting = review(f, f.station(), f.stock(), 0, true);
        var supplied = f.stock().apply(igniting.pending().orElseThrow().cold().orElseThrow());
        var ignited = review(f, igniting, supplied, 1, true);
        assertTrue(ignited.machine().operation().orElseThrow().progress().orElseThrow().running());
        var absent = review(f, ignited, supplied, 100, false);
        assertEquals(0, absent.machine().operation().orElseThrow().progress().orElseThrow().ratePermille());
        assertTrue(absent.machine().operation().orElseThrow().progress().orElseThrow().completedMilliWork() <= 20_000,
                "late observation cannot grant unobserved presence after the original expiry");
    }
    private static final FrontierRuleset RULES = FrontierRulesets.installed("frontier-v3-natural-resources-r41");
    private static final WorldId WORLD = new WorldId("test:owned-bakery");
    private static final SubjectId HOME = new SubjectId("settlement:bakery"), ACTOR = new SubjectId("resident:baker"), WHEAT = new SubjectId("lot:wheat"), COAL = new SubjectId("lot:coal");
    private static final CanonicalOwnerId HOUSE = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, HOME);
    private record Fixture(ProductionStationOwnerState station, ResourceStockGenesis.Source installed, ResourceStockState stock, ProductionStationReview.Attendance attendance) { }
    private static Fixture fixture() {
        var workerStation = new SurfaceAnchor(new BlockPosition(0, 64, 0)); var socket = new SurfaceAnchor(new BlockPosition(0, 64, 1));
        var spec = new ProductionStationSpec(new SubjectId("station:bakery"), new SubjectId("facility:bakery"), new SubjectId("container:bakery"), ProductionEquipment.BENCH,
                ProductionStationSpec.Capability.BAKING, new ProductionStationSpec.WorkplaceId("bakery"), workerStation, socket, FacilityFacing.NORTH, 0, 1, 2);
        var registration = new WorldRegistration(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.WORLD_REGISTRATION, new SubjectId("world:bakery")), UUID.randomUUID(), 1, "a".repeat(64));
        var station = ProductionStationOwnerState.fresh(registration, HOME, spec);
        var authorityOwner = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.ACTOR_EXECUTION, ACTOR);
        var request = new ResidentAuthorityChange.Acquire(authorityOwner, new OwnerOperationId(HOUSE, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.PRODUCTION, new SubjectId("work:bread"), ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.PRODUCTION).interruption()),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var authority = ResidentAuthorityState.vacant(authorityOwner, Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION))).opened(request).completed();
        var input = new CustodyAccount(ContainerResourceAccounts.id(spec.custody(ActorContainerItemOrder.StationPort.INPUT)), spec.custody(ActorContainerItemOrder.StationPort.INPUT), Map.of(WHEAT, 6), Map.of());
        var fuel = new CustodyAccount(ContainerResourceAccounts.id(spec.custody(ActorContainerItemOrder.StationPort.FUEL)), spec.custody(ActorContainerItemOrder.StationPort.FUEL), Map.of(COAL, 2), Map.of());
        var ledger = new FungibleResourceLedger(Map.of(WHEAT, new ResourceLot(WHEAT, HOME, "minecraft:wheat", 6, "earned", List.of()),
                COAL, new ResourceLot(COAL, HOME, "minecraft:coal", 2, "earned", List.of())), Map.of(), Map.of(input.id(), input, fuel.id(), fuel), Map.of());
        var stockOwner = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME);
        var stock = ResourceStockState.fresh(stockOwner, ledger, Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION)), ResourceStockSources.fresh(List.of(ResourceStockSource.fresh(stockOwner, spec.containerId()))));
        var recipe = RULES.production().recipes().stream().filter(value -> value.capability() == ProductionStationSpec.Capability.BAKING && value.product().itemKind().equals(FoodCatalog.BREAD)).findFirst().orElseThrow();
        var operation = new ProductionOperation(new ProductionOperation.Id(new SubjectId("production:bread")), spec.id(), request.successor().activityOwnerId(), recipe.id(),
                new ProductionOperation.FungibleInput(input.id(), Map.of(WHEAT, 3), Map.of()), new SubjectId("lot:bread"), 3, recipe.outputForInput(3), Optional.empty(), false,
                new ProductionOperation.SettlementInitiator(HOME), Optional.empty());
        station = station.started(operation, authority.current().orElseThrow(), 0).apply(station);
        var installed = new ResourceStockGenesis.Source(new ContainerRecord(spec.containerId(), HOME, spec.inventorySize(), ContainerPurpose.PRODUCTION_STATION, Optional.of(spec)),
                new ContainerSurface(spec.containerId(), socket.support().offset(0, 1, 0), ContainerSurfaceStatus.ACTIVE),
                new PhysicalCustodyLease(ReferenceContainerCustody.scopeId(spec.containerId()), spec.containerId(), ReferenceContainerCustody.PROVIDER_ID, 1, 0, 0, PhysicalCustodyLeaseStatus.ACQUIRED, null));
        var bodyOwner = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, ACTOR);
        var body = new ActorBodyOwnerState(new ActorBodyState(bodyOwner, ActorLocation.standingOn(workerStation, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
        return new Fixture(station, installed, stock, new ProductionStationReview.Attendance(authority, body, true, 1000));
    }
    private static ProductionStationOwnerState review(Fixture f, ProductionStationOwnerState state, ResourceStockState stock, long tick, boolean present) {
        var change = ProductionStationReview.review(state, stock, present ? Optional.of(f.attendance()) : Optional.empty(), f.installed(), RULES.production(), RULES.workCatalog(), RULES.tools(), tick);
        if (change.isEmpty()) return state;
        var decoded = ProductionStationOwnerCodec.event(ProductionStationOwnerCodec.event(change.orElseThrow()));
        return ProductionStationOwnerCodec.snapshot(ProductionStationOwnerCodec.snapshot(decoded.apply(state)));
    }
    private static SettlementProductionPlan materialPlan(Fixture f, long sequence, String invocation, String query, String eventId) {
        var operation = f.station().machine().operation().orElseThrow(); var spec = f.station().station();
        var completion = new ProductionCompletion(f.station().owner(), operation.recipeId(), operation.outputId(), Optional.empty(), Optional.of(operation.id()), 1, 1, Map.of());
        var witness = new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionMaterialWitness(invocation,
                List.of(new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionMaterialWitness.Event(eventId, operation.recipeId().value(), Optional.of(spec.id().value()), Optional.empty(), FoodCatalog.BREAD, 2, 2, 1, 0, 1280)),
                List.of(new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionMaterialWitness.Supply(io.farfrontier.palemirror.frontier.v3.model.supply.ProductionMaterialWitness.Origin.LOCAL_INPUT, "minecraft:wheat", 6,
                    0, Optional.empty(), Optional.of(spec.id().value()))),
                List.of(new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionMaterialWitness.Requirement(io.farfrontier.palemirror.frontier.v3.model.supply.ProductionMaterialWitness.Use.INPUT, "minecraft:wheat", 6, 0,
                    Optional.of(eventId), Optional.of(spec.id().value()))),
                List.of(new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionMaterialWitness.Transfer(0, 0, 6)), List.of());
        var programme = new ProductionMaterialProgramme(f.stock().owner(), 0, Optional.of(query), witness,
                Map.of(eventId, new ProductionMaterialProgramme.Station(spec.id(), operation.recipeId().value(), Optional.empty(), Optional.of(completion))));
        var step = new SettlementProductionPlan.Step(operation.outputId(), f.station().owner(), operation.recipeId(), SettlementProductionPlan.Phase.WORK,
                spec.custody(ActorContainerItemOrder.StationPort.INPUT), Optional.of(spec.custody(ActorContainerItemOrder.StationPort.FUEL)), Map.of("minecraft:wheat", 3), Optional.empty(), Map.of(), Optional.empty(), 0, 0, Map.of());
        return new SettlementProductionPlan(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME), sequence, Set.of(), Set.of("minecraft:wheat", FoodCatalog.BREAD), List.of(step),
                Map.of(), List.of(), new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan(Map.of()), Map.of(), List.of(), List.of(), List.of(), List.of(), Optional.of(programme));
    }
    private static Fixture productFixture(String product, ProductionEquipment.Id equipment) {
        var base = fixture(); var recipe = RULES.production().recipes().stream().filter(value -> value.product().itemKind().equals(product)
                && !(value.outcome() instanceof ProductionRecipeOutcome.Repair)).findFirst().orElseThrow();
        var old = base.station().station();
        var spec = new ProductionStationSpec(old.id(), old.facilityId(), old.containerId(), equipment, recipe.capability(), old.workplaceId(),
                old.workerStation(), old.socketSurface(), old.facing(), List.of(0, 1), 2, equipment.equals(ProductionEquipment.WOODWORKING) ? OptionalInt.empty() : OptionalInt.of(3), OptionalInt.empty());
        var declaration = ((ProductionOutputAuthority.Independent) base.station().machine().outputAuthority()).world();
        var station = ProductionStationOwnerState.fresh(declaration, HOME, spec);
        var lots = new TreeMap<SubjectId, ResourceLot>(); var inputLots = new TreeMap<SubjectId, Integer>(); var consume = new TreeMap<SubjectId, Integer>();
        ProductionRecipeInputs.select(recipe, kind -> 0L).forEach((kind, quantity) -> {
            var id = new SubjectId("lot:input-" + inputLots.size());
            lots.put(id, new ResourceLot(id, HOME, kind, quantity * 2, "finite-test-stock", List.of())); inputLots.put(id, quantity * 2); consume.put(id, quantity);
        });
        var input = new CustodyAccount(ContainerResourceAccounts.id(spec.custody(ActorContainerItemOrder.StationPort.INPUT)), spec.custody(ActorContainerItemOrder.StationPort.INPUT), inputLots, Map.of());
        var accounts = new HashMap<SubjectId, CustodyAccount>();
        accounts.put(input.id(), input);
        if (spec.fuelSlot().isPresent()) {
            lots.put(COAL, new ResourceLot(COAL, HOME, "minecraft:coal", 2, "finite-test-fuel", List.of()));
            var port = spec.custody(ActorContainerItemOrder.StationPort.FUEL);
            var fuel = new CustodyAccount(ContainerResourceAccounts.id(port), port, Map.of(COAL, 2), Map.of());
            accounts.put(fuel.id(), fuel);
        }
        var stock = ResourceStockState.fresh(base.stock().owner(), new FungibleResourceLedger(lots, Map.of(), accounts, Map.of()),
                base.stock().controllers(), base.stock().sources());
        var grant = base.station().worker().orElseThrow();
        var operation = new ProductionOperation(new ProductionOperation.Id(new SubjectId("production:product")), spec.id(), grant.execution().activityOwnerId(), recipe.id(),
                new ProductionOperation.FungibleInput(input.id(), consume, Map.of()), new SubjectId("item:product"), recipe.inputUnitsPerBatch(), recipe.product().quantity(),
                Optional.empty(), false, new ProductionOperation.SettlementInitiator(HOME), Optional.empty());
        station = station.started(operation, grant, 0).apply(station);
        var source = new ResourceStockGenesis.Source(new ContainerRecord(spec.containerId(), HOME, spec.inventorySize(), ContainerPurpose.PRODUCTION_STATION, Optional.of(spec)),
                base.installed().surface(), base.installed().custody());
        return new Fixture(station, source, stock, base.attendance());
    }
    @Test void unpoweredWorkshopCanBindSuppliedWorkWithoutAFuelPort() {
        var f = productFixture("minecraft:oak_planks", ProductionEquipment.WOODWORKING);
        var active = f.station();
        var spec = active.station();
        assertTrue(spec.fuelSlot().isEmpty());
        var registration = ((ProductionOutputAuthority.Independent) active.machine().outputAuthority()).world();
        var station = ProductionStationOwnerState.fresh(registration, HOME, spec);
        var recipe = RULES.production().require(active.machine().operation().orElseThrow().recipeId());
        var order = new StationSupplyOrder(station.owner(), 1, recipe.id(), 1, ProductionRecipeInputs.select(recipe, kind -> 0L),
                Optional.empty(), new SubjectId("lot:unpowered-work"));
        station = station.prepared(order).apply(station);
        assertTrue(StationSupplyPlanning.ready(RULES, station, f.stock(), List.of(), 1000, 0));
        assertEquals(1, StationSupplyPlanning.suppliedBatch(RULES.workCatalog(), RULES.production(), station, f.stock(), 1000, 0).orElseThrow().batches());
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"false,4,0", "true,4,0", "false,3,0", "true,3,0", "false,4,4", "true,4,4"})
    void ingredientWithdrawalCancelsOnlyUntransformedWorkWithoutRestoringOrSpendingOtherInputs(
            boolean completed, int ironTaken, int sticksTaken) {
        var f = productFixture("minecraft:iron_hoe", ProductionEquipment.FORGE);
        var operation = f.station().machine().operation().orElseThrow();
        long required = RULES.workCatalog().require("minecraft:iron_hoe", WorkOperation.PRODUCE).workUnits();
        var progress = WorkProgress.pending(required, 0);
        if (completed) progress = progress.resume(0, 1000, required).pause(required);
        operation = operation.withProgress(progress);
        var station = new ProductionStationOwnerState(f.station().owner(), HOME, f.station().station(), f.station().revision(),
                f.station().machine().replace(f.station().machine().operation().orElseThrow(), operation),
                f.station().worker(), Optional.empty(), 0);
        var stock = f.stock();
        var withdrawal = ResourceStockOperatorWithdrawal.prepare(stock, station.station().containerId(), "minecraft:iron_ingot", ironTaken).orElseThrow();
        stock = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(stock.apply(ResourceStockCodec.event(ResourceStockCodec.event(withdrawal)))));
        if (sticksTaken != 0) {
            withdrawal = ResourceStockOperatorWithdrawal.prepare(stock, station.station().containerId(), "minecraft:stick", sticksTaken).orElseThrow();
            stock = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(stock.apply(ResourceStockCodec.event(ResourceStockCodec.event(withdrawal)))));
        }
        var cancelled = review(f, station, stock, required, true);
        assertTrue(cancelled.machine().operation().isEmpty());
        assertTrue(cancelled.worker().isEmpty());
        assertTrue(cancelled.pending().isEmpty(), "lost input cannot request a material debit");
        assertTrue(cancelled.machine().outputAdmission().isEmpty(), "lost input cannot create a tool");
        assertEquals(4 - ironTaken, stock.resources().totalQuantity(HOME, "minecraft:iron_ingot"));
        assertEquals(4 - sticksTaken, stock.resources().totalQuantity(HOME, "minecraft:stick"));
        assertEquals(2, stock.resources().totalQuantity(HOME, "minecraft:coal"), "cancellation cannot burn unused fuel");
        assertFalse(stock.resources().lots().containsKey(operation.outputId()));
        assertSame(cancelled, review(f, cancelled, stock, required + 1, true), "recovery cannot resurrect lost stock or restart cancelled work");
    }

    @Test void loadedStationCreatesItsToolBeforeWaitingForTheStockReceipt() {
        var f = productFixture("minecraft:iron_hoe", ProductionEquipment.FORGE); var state = f.station(); var stock = f.stock(); long tick = 0;
        for (; tick < 10000; tick += 20) {
            state = review(f, state, stock, tick, true);
            var effect = state.pending().orElse(null);
            if (effect == null) continue;
            if (effect.use() instanceof StationStockUse.Manufacture) break;
            stock = stock.apply(effect.cold().orElseThrow());
        }
        var use = (StationStockUse.Manufacture) state.pending().orElseThrow().use();
        var input = stock.resources().accounts().get(use.expected().id()); var bindings = new ArrayList<PhysicalStackBinding>(); int slot = 0;
        for (var lot : new TreeMap<>(input.lotQuantities()).entrySet()) bindings.add(new PhysicalStackBinding(new SubjectId("binding:make-" + slot), input.id(),
                new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(f.station().station().containerId(), slot++)), 1,
                stock.resources().lots().get(lot.getKey()).itemKind(), Map.of(lot.getKey(), lot.getValue()), Map.of()));
        var hot = io.farfrontier.palemirror.frontier.v3.model.OwnedStockFixtures.fresh(stock.owner(), stock.resources().rebind(input.id(), 1, bindings), stock.controllers());
        var effect = new StationStockNative(use, new ResourceStockLayout.Container(stock.owner(), (ResourceCustody.Container) input.custody(), f.installed().custody()), bindings);
        var prepared = hot.prepareNative(UUID.randomUUID(), effect, "a".repeat(64), hot.nativeEffects().admitted());
        var publisher = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, HOME);
        var observed = new ResourceStockNativeChange.Observed(prepared, new OwnerOperationId(publisher, OwnerOperationId.Kind.RESOURCE_NATIVE_OUTCOME, prepared.operation().sequence()),
                ResourceStockChange.Outcome.APPLIED, UUID.randomUUID(), prepared.fingerprint());
        var closed = new ResourceStockNativeChange.Closed(observed, new OwnerOperationId(publisher, OwnerOperationId.Kind.RESOURCE_NATIVE_CLOSED, prepared.operation().sequence()));
        hot = hot.apply(prepared).apply(observed).apply(closed);
        state = new ProductionStationOwnerState(state.owner(), HOME, state.station(), state.revision(), state.machine(), state.worker(),
                Optional.of(new ProductionStationOwnerState.Effect(prepared.intentId(), use, Optional.empty(), Optional.of(effect), false)), state.nextReviewTick());
        var finished = decide(f, state, hot, tick); state = finished.change().orElseThrow().apply(state);
        assertEquals(Set.of(ProductionStationReview.Reason.OUTPUT_CREATION), finished.gate().reasons(), "the finished batch asks for its tool, not for the stock");
        assertFalse(state.adopted(prepared.intentId(), use), "stock keeps its receipt until the tool exists");
        assertEquals(Set.of(ProductionStationReview.Reason.OUTPUT_CREATION), decide(f, state, hot, tick + 1).gate().reasons(), "a repeated review cannot fall into the mutual wait");
        var birth = state.machine().outputAdmission().orElseThrow();
        state = new ProductionStationOwnerState.Changed(state.revision(), state.machine().acknowledgeOutput(new ExactEquipmentOwnerRecord.Initialized(
                birth.request().authority().world(), birth.request(), birth.request().initial(WORLD))), state.worker(), state.pending(), state.nextReviewTick()).apply(state);
        assertTrue(state.adopted(prepared.intentId(), use));
        assertEquals(Set.of(ProductionStationReview.Reason.EFFECT_RELEASE), decide(f, state, hot, tick + 2).gate().reasons());
        hot = hot.apply(new ResourceStockNativeChange.Acknowledged(closed, new OwnerOperationId(publisher,
                OwnerOperationId.Kind.RESOURCE_NATIVE_ACKNOWLEDGED, prepared.operation().sequence())));
        assertTrue(review(f, state, hot, tick + 3, false).pending().isEmpty(), "the forge is free for its next order");
    }
    private static ProductionStationReview.Decision decide(Fixture f, ProductionStationOwnerState state, ResourceStockState stock, long tick) {
        return ProductionStationReview.decide(state, stock, Optional.empty(), f.installed(), RULES.production(), RULES.workCatalog(), RULES.tools(), tick, Optional.empty());
    }

    @Test void individualManufactureRetainsOneBirthAcrossRecoveryWithoutInventingAFungibleToolOrSpendingMaterialsTwice() {
        var f = productFixture("minecraft:iron_hoe", ProductionEquipment.FORGE); var state = f.station(); var stock = f.stock();
        for (long tick = 0; tick < 10000; tick += 20) {
            state = review(f, state, stock, tick, true);
            var effect = state.pending().orElse(null);
            if (effect == null) continue;
            var use = effect.cold().orElseThrow(); use.use().validate(RULES.production(), RULES.workCatalog(), stock.resources());
            stock = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(stock.apply(ResourceStockCodec.event(ResourceStockCodec.event(use)))));
            assertSame(stock, stock.apply(use), "delivery retry cannot debit twice");
            if (use.use() instanceof StationStockUse.Manufacture) { state = review(f, state, stock, tick + 1, false); break; }
        }
        var birth = state.machine().outputAdmission().orElseThrow(); assertFalse(birth.acknowledged());
        var pendingCoverage = ProductionEquipmentCoverage.read(RULES, HOME, List.of(), List.of(state), stock, List.of());
        assertTrue(pendingCoverage.physical().isEmpty(), "pending birth is not productive equipment");
        assertEquals(List.of(birth.request().item().id()), pendingCoverage.projected().stream().map(EquipmentStockProjection.Unit::id).toList(),
                "actual transformed birth covers acquisition without another manufacture");
        assertInstanceOf(StationEquipmentOrigin.class, birth.request());
        assertEquals(0, stock.resources().totalQuantity(HOME, "minecraft:iron_hoe"));
        assertEquals(2, stock.resources().totalQuantity(HOME, "minecraft:iron_ingot"));
        assertEquals(2, stock.resources().totalQuantity(HOME, "minecraft:stick"));
        assertEquals(RULES.tools().require("minecraft:iron_hoe").pristine(), birth.request().item().condition());
        var created = new ExactEquipmentOwnerRecord.Initialized(birth.request().authority().world(), birth.request(), birth.request().initial(WORLD));
        var restored = (ExactEquipmentOwnerRecord.Initialized) ExactEquipmentOwnerCodec.event(ExactEquipmentOwnerCodec.event(created));
        assertEquals(created, restored); assertTrue(restored.initial().permittedUses().containsKey(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.FORESTRY, HOME)));
        var unacknowledged = state.machine();
        assertThrows(IllegalArgumentException.class, () -> unacknowledged.outputDeparted(birth.request()));
        var job = new HouseholdProductionJob(f.station().worker().orElseThrow().request(), f.station().station(), f.station().machine().operation().orElseThrow(), List.of(),
                new HouseholdProductionJob.EquipmentDelivery(birth.target(),
                        new ShipmentEndpoint.ProductionPort(HOME, f.station().station(), ActorContainerItemOrder.StationPort.OUTPUT, f.station().station().workerStation()),
                        new ShipmentEndpoint.Storage(HOME, new SubjectId("container:tool-depot"), f.station().station().workerStation(), Optional.empty(), f.station().station().workerStation()),
                        Optional.empty(), Optional.empty()), SettlementActivityState.Stage.ACTIVE, 0, HouseholdProductionJob.Phase.WORK,
                f.attendance().body().body().location().supportingSurface(), Optional.empty(), 10000, 1, Optional.empty());
        assertTrue(job.transports().isEmpty(), "an exact tool cannot enter a fungible delivery");
        var person = new SettlementActivityState.Person(ResidentNutrition.nourishedAtTick(0, RULES.residentLife()), ResidentStarvation.NONE, Optional.empty(), 0, Optional.of(job));
        var household = SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(new SettlementActivityState(HOUSE, 0, Map.of(ACTOR, person), Optional.empty())));
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME),
                new ResidentWorkPermissions(Map.of(ResidentWorkKind.PRODUCTION, Set.of(ACTOR))));
        var machineState = state; var materialsState = stock;
        java.util.function.Function<Optional<StationEquipmentOrigin>, SettlementProductionReview.Input> observation = proof -> new SettlementProductionReview.Input(person,
                f.attendance().authority(), f.attendance().body(), materialsState, economy, Optional.of(machineState), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), false, 10000, proof, Optional.of(restored.initial()), Optional.empty(), Optional.empty());
        assertTrue(SettlementProductionReview.review(household, observation.apply(Optional.empty())).isEmpty(), "completed station work alone does not acknowledge its child");
        var reserving = SettlementProductionReview.review(household, observation.apply(Optional.of((StationEquipmentOrigin) restored.source()))).orElseThrow().apply(household);
        var deliveryJob = reserving.people().get(ACTOR).production().orElseThrow();
        assertEquals(SettlementActivityState.Stage.ACTIVE, deliveryJob.stage(), "birth alone must not abandon a blocked single output slot");
        assertEquals(HouseholdProductionJob.Phase.TO_SOURCE, deliveryJob.phase());
        var delivery = (HouseholdProductionJob.EquipmentDelivery) deliveryJob.output();
        assertEquals(delivery.reservation().orElseThrow(), delivery.request().orElseThrow());
        assertEquals(reserving, SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(reserving)), "the pending pickup survives checkpoint/recovery");
        var request = delivery.reservation().orElseThrow();
        var accepted = restored.initial().apply(request);
        accepted = accepted.apply(new ExactEquipmentChange.Release(accepted.owner(),
                new OwnerOperationId(HOUSE, OwnerOperationId.Kind.EQUIPMENT_RELEASE, request.operation().sequence() + 1), request.operation()));
        var stale = new SettlementProductionReview.Input(reserving.people().get(ACTOR), f.attendance().authority(), f.attendance().body(), materialsState, economy,
                Optional.of(machineState), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false,
                10002, Optional.of((StationEquipmentOrigin) restored.source()), Optional.of(accepted), Optional.empty(), Optional.of(request));
        var retry = SettlementProductionReview.review(reserving, stale).orElseThrow().apply(reserving).people().get(ACTOR).production().orElseThrow();
        assertEquals(HouseholdProductionJob.Phase.WORK, retry.phase(), "a refused stale claim must reconsider instead of waiting forever");
        assertTrue(((HouseholdProductionJob.EquipmentDelivery) retry.output()).reservation().isEmpty());
        // Arranged canonical receipt, not a native lease/actor test: the parent's
        // transport feedback must not override the exact owner's settled result.
        var reservedItem = restored.initial().apply(request);
        var base = outputLease(f, reservedItem.item(), delivery.source(), f.station().station().outputSlot(), true).claim();
        var sourceUse = new ContainerColdLease.Claim(base.source(), new OwnerOperationId(reservedItem.owner(), OwnerOperationId.Kind.CONTAINER_COLD_USE, reservedItem.revision() + 1),
                base.actor(), base.item(), base.direction(), base.slot(), base.capacity(), base.exact(), base.endpoint());
        var body = f.attendance().body();
        var vacancy = new ActorBodyTravel.Vacancy(body.body().owner(), ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0);
        var coldUse = new ColdEquipmentUse.Prepared(reservedItem.owner(), new OwnerOperationId(HOUSE, OwnerOperationId.Kind.EQUIPMENT_COLD_TRANSFER, 2),
                reservedItem.revision(), request.operation(), f.attendance().authority().current().orElseThrow(), body, vacancy, sourceUse);
        var completed = reservedItem.apply(coldUse).apply(new ColdEquipmentUse.Applied(coldUse, new ContainerColdLease(sourceUse, 1)))
                .apply(new ColdEquipmentUse.Closed(coldUse, true));
        var pendingJob = deliveryJob.equipment(delivery.progress(delivery.reservation(), Optional.of(coldUse)), HouseholdProductionJob.Phase.TAKE, 10002);
        var pendingPerson = person.withProduction(Optional.of(pendingJob));
        var pendingHome = new SettlementActivityState(HOUSE, 2, Map.of(ACTOR, pendingPerson), Optional.empty());
        var lateFeedback = new SettlementProductionReview.Input(pendingPerson, f.attendance().authority(), body, materialsState, economy,
                Optional.of(machineState), Optional.empty(), Optional.empty(), Optional.of(new ResourceStockColdChange.Actor(body, vacancy)),
                Optional.empty(), Optional.empty(), Optional.empty(), false, 10003, Optional.of((StationEquipmentOrigin) restored.source()),
                Optional.of(completed), Optional.empty(), Optional.of(coldUse));
        var progressed = SettlementProductionReview.review(pendingHome, lateFeedback).orElseThrow().apply(pendingHome).people().get(ACTOR).production().orElseThrow();
        assertEquals(HouseholdProductionJob.Phase.TO_DESTINATION, progressed.phase(), "a positively completed pickup cannot become another wait at its empty source");
        var replacement = new SubjectId("container:tool-fallback");
        var contact = SurfaceAnchor.at(4, 64, 1);
        var receiver = new ShipmentEndpoint.Storage(HOME, replacement, contact, Optional.empty(), contact);
        var sources = new ArrayList<>(materialsState.sources().containers().values());
        sources.add(ResourceStockSource.fresh(materialsState.owner(), replacement));
        var receivingStock = ResourceStockState.fresh(materialsState.owner(), materialsState.resources(), materialsState.controllers(), ResourceStockSources.fresh(sources));
        var carrying = productionHome(progressed);
        var newReceiver = new SettlementProductionReview.Input(carrying.people().get(ACTOR), f.attendance().authority(), body, receivingStock, economy,
                Optional.of(machineState), Optional.empty(), Optional.empty(), Optional.of(new ResourceStockColdChange.Actor(body, vacancy)),
                Optional.empty(), Optional.empty(), Optional.empty(), false, 10004, Optional.of((StationEquipmentOrigin) restored.source()),
                Optional.of(completed), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(receiver));
        var retargeted = SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(SettlementProductionReview.review(carrying, newReceiver).orElseThrow().apply(carrying)))
                .people().get(ACTOR).production().orElseThrow();
        assertEquals(receiver, retargeted.equipmentTransport().destination());
        assertEquals(progressed.equipmentTransport().reservation(), retargeted.equipmentTransport().reservation());
        assertEquals(progressed.admission(), retargeted.admission());
        assertEquals(new InventoryCustody.Actor(ACTOR), completed.item().custody());
        assertEquals(restored.initial().item().condition(), completed.item().condition());
        assertTrue(retargeted.equipmentTransport().request().isEmpty());

        var consumer = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.ACTOR_EXECUTION, new SubjectId("resident:consumer"));
        var forest = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.FORESTRY, HOME);
        var activity = new ResidentAuthorityChange.Acquire(consumer, new OwnerOperationId(forest, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.FORESTRY, new SubjectId("work:consumer"), ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var consumerClaim = new ExactEquipmentChange.Reserve(restored.initial().owner(), new OwnerOperationId(forest, OwnerOperationId.Kind.EQUIPMENT_RESERVE, 1),
                0, restored.initial().item(), activity, delivery.source());
        var claimed = restored.initial().apply(consumerClaim);
        var raced = new SettlementProductionReview.Input(person, f.attendance().authority(), f.attendance().body(), materialsState, economy,
                Optional.of(machineState), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false,
                10003, Optional.of((StationEquipmentOrigin) restored.source()), Optional.of(claimed), Optional.empty(), Optional.empty());
        var yielded = SettlementProductionReview.review(household, raced);
        assertTrue(yielded.isPresent(), "a producer must vacate its output when its consumer already owns the pickup, instead of blocking that consumer");
        assertEquals(SettlementActivityState.Stage.RELEASING, yielded.orElseThrow().apply(household).people().get(ACTOR).production().orElseThrow().stage());
        var acknowledged = state.machine().acknowledgeOutput(restored);
        assertSame(acknowledged, acknowledged.acknowledgeOutput(restored));
        assertCrewExpansionAfterReceipt(restored.initial(), state, stock);
        assertSame(state, review(f, state, stock, 10001, false), "an uncollected exact output cannot be cleared as an empty fungible port");
    }
    /** Use the recovered product from the station above. Two symmetric
     * cells, two equally skilled workers, time for just one round. */
    private static void assertCrewExpansionAfterReceipt(ExactEquipmentState received,
            ProductionStationOwnerState station, ResourceStockState stock) {
        var boot = FrontierBootstrapper.create(WORLD, 140, FrontierRulesets.installed("frontier-v3-clinical-care-r35"));
        var seed = HumanPopulation.initialProfile(boot, boot.settlements().getFirst().residents().getFirst(), 0);
        var crew = List.of("one", "two").stream().map(id -> new ResidentProfile(new SubjectId("resident:" + id),
                seed.householdId(), HOME, seed.role(), seed.name(), seed.birthTick(), seed.skills(), seed.capabilities(),
                seed.characteristics(), seed.combatStyle(), seed.combatProfile())).toList();
        var floor = new SurfaceAnchor(new BlockPosition(0, 64, 0));
        var site = new SubjectId("site:wheat");
        var a = new ResourceFieldLayout.CellId(1); var b = new ResourceFieldLayout.CellId(2);
        var layout = new ResourceFieldLayout(1, 3, List.of(
                new ResourceFieldLayout.Cell(a, floor.support().offset(-1, 1, 0), floor.offset(-1, 0, 0), floor.offset(-1, 0, 0)),
                new ResourceFieldLayout.Cell(b, floor.support().offset(1, 1, 0), floor.offset(1, 0, 0), floor.offset(1, 0, 0))), List.of());
        var mature = new ResourceFieldCycle.CellState(ResourceFieldCycle.Soil.FARMLAND, ResourceFieldCycle.Crop.MATURE,
                ResourceSiteLifecycle.MATURE_STAGE, false, false);
        var declaration = new ResourceSiteDeclaration(site, HOME, new SubjectId("structure:farm"),
                ResourceSiteKind.WHEAT_FIELD, new FieldLandOrigin(FieldLandOrigin.Kind.SURVEYED,
                        Map.of(a, ResourceFieldCycle.Soil.DIRT, b, ResourceFieldCycle.Soil.DIRT)));
        var soil = new ResourceFieldCycle.CellState(ResourceFieldCycle.Soil.DIRT, ResourceFieldCycle.Crop.ABSENT, 0, false, false);
        var bare = new ResourceSiteState(Map.of(), Map.of(), Map.of())
                .declare(declaration, ResourceFieldCycle.restore(site, layout, 1, Map.of(a, soil, b, soil)));
        var fields = bare.replace(bare.site(site), ResourceFieldCycle.restore(site, layout, 1, Map.of(a, mature, b, mature)));
        var stores = Map.of(ResourceSiteKind.WHEAT_FIELD, List.of(floor.support()));
        var item = received.item();
        var original = new ExactItemStack(new SubjectId("item:original"), HOME, item.itemKind(), 1,
                new InventoryCustody.Actor(crew.getFirst().id()), item.condition());
        var first = FieldSupplyCapacity.quote(boot, HOME, fields, crew, List.of(original), stores,
                Map.of(), new SupplyPlanningWindow(24000), Map.of(), OptionalLong.of(3200));
        var interval = new SupplyPlanningWindow(first.processes().getFirst().releases().getFirst().afterTicks());
        var prior = FieldSupplyCapacity.quote(boot, HOME, fields, crew, List.of(original), stores,
                Map.of(), interval, Map.of(), OptionalLong.of(3200));
        assertFalse(prior.expansions().isEmpty());
        var exact = ProductionEquipmentCoverage.read(RULES, HOME, List.of(received), List.of(station), stock, List.of());
        assertEquals(1, exact.physical().size());
        assertTrue(EquipmentSourceAccess.workPortAvailable(item, List.of(station)));
        var current = FieldSupplyCapacity.quote(boot, HOME, fields, crew, List.of(original, item), stores,
                Map.of(), interval, Map.of(), OptionalLong.of(3200));
        var supported = current.processes().getFirst();
        assertTrue(current.expansions().isEmpty());
        assertEquals(2 * prior.processes().getFirst().maximumBatches(), supported.maximumBatches());
        assertEquals(Set.of(item.id().value(), original.id().value()), supported.finite().orElseThrow().available().keySet());
    }

    @Test void exactStationPickupUsesOnlyItsDeclaredOutputAndReturnsToOrdinaryStorage() {
        var f = productFixture("minecraft:iron_hoe", ProductionEquipment.FORGE); var spec = f.station().station();
        var item = ProductionIndividualResult.resolve(RULES.production().require(f.station().machine().operation().orElseThrow().recipeId()), RULES.tools(),
                new SubjectId("item:source-tool"), HOME, new InventoryCustody.ContainerSlot(spec.containerId(), spec.outputSlot()), Optional.empty());
        var endpoint = new ShipmentEndpoint.ProductionPort(HOME, spec, ActorContainerItemOrder.StationPort.OUTPUT, spec.workerStation());
        assertTrue(EquipmentSourceAccess.permits(f.installed().container(), item, endpoint, spec.outputSlot(), true));
        assertFalse(EquipmentSourceAccess.permits(f.installed().container(), item, endpoint, spec.outputSlot(), false));
        assertFalse(EquipmentSourceAccess.permits(f.installed().container(), item, endpoint, spec.inputSlots().getFirst(), true));
        assertFalse(EquipmentSourceAccess.permits(f.installed().container(), item, new ShipmentEndpoint.ProductionPort(new SubjectId("settlement:other"), spec,
                ActorContainerItemOrder.StationPort.OUTPUT, spec.workerStation()), spec.outputSlot(), true));
        var source = new EquipmentContainerMove.StationOutput(f.installed().container(), f.installed().surface(), f.installed().custody());
        assertTrue(EquipmentSourceAccess.returning(List.of(source), item).isEmpty(), "a workshop output is never a warehouse return");
        assertTrue(EquipmentSourceAccess.returning(Map.of(spec.containerId(), source), item).isEmpty(), "addressing a station cannot turn it into a warehouse return");
    }
    private static ResourceStockSourceChange.ColdHeld outputLease(Fixture f, ExactItemStack item, ShipmentEndpoint endpoint, int slot, boolean taking) {
        var source = f.stock().sources().containers().get(f.installed().container().id());
        var owner = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.EXACT_CUSTODY, item.id());
        var exact = new ContainerExactImage(f.stock().owner(), source.container(), taking ? Map.of(slot, new ContainerExactImage.Entry(owner, item)) : Map.of());
        var publisher = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, HOME);
        var capacity = new ColdContainerCapacity(publisher, source, f.installed().container().compartmentLayout(), exact.slots().keySet());
        var claim = new ContainerColdLease.Claim(source, new OwnerOperationId(owner, OwnerOperationId.Kind.CONTAINER_COLD_USE, 1), ACTOR, item,
                taking ? ActorContainerItemOrder.Direction.TAKE : ActorContainerItemOrder.Direction.PLACE, slot, capacity, exact, endpoint);
        return new ResourceStockSourceChange.ColdHeld(source, claim.operation(), claim);
    }
    @Test void coldPickupEntersTheActualSourceAdmissionGateAndCannotTurnOtherMachinePortsIntoStorage() {
        var f = productFixture("minecraft:iron_hoe", ProductionEquipment.FORGE); var spec = f.station().station();
        var item = ProductionIndividualResult.resolve(RULES.production().require(f.station().machine().operation().orElseThrow().recipeId()), RULES.tools(),
                new SubjectId("item:leased-output"), HOME, new InventoryCustody.ContainerSlot(spec.containerId(), spec.outputSlot()), Optional.empty());
        var endpoint = new ShipmentEndpoint.ProductionPort(HOME, spec, ActorContainerItemOrder.StationPort.OUTPUT, spec.workerStation());
        var genesis = new ResourceStockGenesis(HOME, f.stock().resources(), List.of(f.installed()));
        var held = outputLease(f, item, endpoint, spec.outputSlot(), true);
        assertTrue(genesis.admits(held, WORLD), "the real stock owner checks genesis before applying even a model-legal source lease");
        var stock = genesis.initial(WORLD).apply(ResourceStockCodec.event(ResourceStockCodec.event(held)));
        var source = stock.sources().containers().get(spec.containerId());
        assertEquals(held.claim(), source.coldLease().orElseThrow().claim());
        assertSame(stock, stock.apply(held), "redelivery must not allocate another source lease");
        assertFalse(genesis.admits(held, new WorldId("test:other-world")));
        assertFalse(genesis.admits(outputLease(f, item, new ShipmentEndpoint.ProductionPort(HOME, spec, ActorContainerItemOrder.StationPort.INPUT,
                spec.workerStation()), spec.outputSlot(), true), WORLD));
        int input = spec.inputSlots().getFirst();
        assertFalse(genesis.admits(outputLease(f, item.withCustody(new InventoryCustody.ContainerSlot(spec.containerId(), input)), endpoint, input, true), WORLD));
        assertFalse(genesis.admits(outputLease(f, item.withCustody(new InventoryCustody.Actor(ACTOR)), endpoint, spec.outputSlot(), false), WORLD));
        var far = new ResourceStockGenesis.Source(f.installed().container(), new ContainerSurface(spec.containerId(), spec.socketSurface().support().offset(32, 1, 0),
                ContainerSurfaceStatus.ACTIVE), f.installed().custody());
        assertFalse(new ResourceStockGenesis(HOME, f.stock().resources(), List.of(far)).admits(held, WORLD), "station pickup still requires physical reach");
        assertThrows(IllegalArgumentException.class, () -> outputLease(f, item, new ShipmentEndpoint.ProductionPort(new SubjectId("settlement:other"), spec,
                ActorContainerItemOrder.StationPort.OUTPUT, spec.workerStation()), spec.outputSlot(), true));
    }
    @Test void automaticSmeltingWaitsForFiniteFuelAndThenAdvancesWithoutAttendance() {
        var f = productFixture("minecraft:iron_ingot", ProductionEquipment.SMELTER);
        var spec = f.station().station(); var recipe = RULES.production().require(f.station().machine().operation().orElseThrow().recipeId());
        var machine = ProductionStations.Machine.installed(spec.id()).assignOutput((ProductionOutputAuthority.Independent) f.station().machine().outputAuthority());
        var order = new StationSupplyOrder(f.station().owner(), 1, recipe.id(), 1, Map.of("minecraft:raw_iron", 1), Optional.empty(), new SubjectId("lot:automatic-first"));
        var idle = new ProductionStationOwnerState(f.station().owner(), HOME, spec, 1, machine, Optional.empty(), Optional.empty(), Long.MAX_VALUE, Optional.of(order));
        assertFalse(StationSupplyPlanning.requiresWorker(RULES.production(), idle));
        var input = ContainerResourceAccounts.id(spec.custody(ActorContainerItemOrder.StationPort.INPUT));
        var noInput = ResourceStockState.fresh(f.stock().owner(), f.stock().resources().destroy(input,
                f.stock().resources().accounts().get(input).lotQuantities(), Map.of()), f.stock().controllers(), f.stock().sources());
        assertEquals(idle, review(f, idle, noInput, 0, false), "a supplied order cannot invent its missing input");
        var fuel = ContainerResourceAccounts.id(f.station().station().custody(ActorContainerItemOrder.StationPort.FUEL));
        var noFuel = ResourceStockState.fresh(f.stock().owner(), f.stock().resources().destroy(fuel, Map.of(COAL, 2), Map.of()), f.stock().controllers(), f.stock().sources());
        var state = review(f, idle, noFuel, 0, false);
        assertTrue(state.worker().isEmpty(), "automatic start must not fabricate a resident's grant");
        assertEquals(Optional.of(order), state.supply());
        assertTrue(state.machine().operation().isEmpty());
        assertEquals(state, review(f, state, noFuel, 200, false));
        var stock = f.stock();
        state = review(f, state, stock, 200, false);
        assertTrue(state.supply().isEmpty());
        for (long tick = 201; tick < 5000 && !state.machine().operation().orElseThrow().transformed(); tick += 20) {
            state = review(f, state, stock, tick, false);
            if (state.pending().isPresent()) {
                var use = state.pending().orElseThrow().cold().orElseThrow(); stock = stock.apply(use);
                state = review(f, state, stock, tick + 1, false);
            }
        }
        assertTrue(state.machine().operation().orElseThrow().transformed());
        assertEquals(1, stock.resources().totalQuantity(HOME, "minecraft:iron_ingot"));
        assertEquals(1, stock.resources().totalQuantity(HOME, "minecraft:raw_iron"));
        assertEquals(1, stock.resources().totalQuantity(HOME, "minecraft:coal"));
        var first = state.machine().operation().orElseThrow().id();
        var successor = new StationSupplyOrder(state.owner(), state.revision() + 1, recipe.id(), 1, Map.of("minecraft:raw_iron", 1), Optional.empty(), new SubjectId("lot:automatic-second"));
        state = state.prepared(successor).apply(state);
        state = review(f, state, stock, 5000, false);
        assertNotEquals(first, state.machine().operation().orElseThrow().id(), "compatible prior OUTPUT must not block the supplied successor");
        assertTrue(state.worker().isEmpty());
        assertEquals(1, stock.resources().totalQuantity(HOME, "minecraft:iron_ingot"), "starting is not manufacturing");
        for (long tick = 5001; tick < 10000 && !state.machine().operation().orElseThrow().transformed(); tick += 20) {
            state = review(f, state, stock, tick, false);
            if (state.pending().isPresent()) {
                stock = stock.apply(state.pending().orElseThrow().cold().orElseThrow());
                state = review(f, state, stock, tick + 1, false);
            }
        }
        assertTrue(state.machine().operation().orElseThrow().transformed());
        assertEquals(2, stock.resources().totalQuantity(HOME, "minecraft:iron_ingot"));
        assertEquals(0, stock.resources().totalQuantity(HOME, "minecraft:raw_iron"));
    }
    @Test void unpoweredBakerCanClearTheDeliveryContactButPendingAndRunningWorkCannot() {
        var f = fixture(); var operation = f.station().machine().operation().orElseThrow();
        var grant = f.station().worker().orElseThrow();
        var account = ContainerResourceAccounts.id(f.station().station().custody(ActorContainerItemOrder.StationPort.FUEL));
        var empty = ResourceStockState.fresh(f.stock().owner(), f.stock().resources().destroy(account, Map.of(COAL, 2), Map.of()), f.stock().controllers(), f.stock().sources());
        assertFalse(f.station().permitsCourtesy(grant, operation), "not-yet-reviewed work has no paused clock");
        var paused = review(f, f.station(), empty, 0, true);
        assertTrue(paused.permitsCourtesy(grant, operation), "waiting for a delivery must permit leaving its occupied contact");
        var igniting = review(f, paused, f.stock(), 20, true);
        assertFalse(igniting.permitsCourtesy(grant, operation), "an admitted station mutation must finish first");
        var stock = f.stock().apply(igniting.pending().orElseThrow().cold().orElseThrow());
        var powered = review(f, igniting, stock, 21, true);
        var away = review(f, powered, stock, 22, false);
        long completed = away.machine().operation().orElseThrow().progress().orElseThrow().completedMilliWork();
        away = review(f, away, stock, 100, false);
        assertEquals(completed, away.machine().operation().orElseThrow().progress().orElseThrow().completedMilliWork(), "clearing the contact cannot work remotely");
        var returned = review(f, away, stock, 101, true);
        assertFalse(returned.permitsCourtesy(grant, operation), "ordinary attendance resumes the retained operation");
    }

    @Test void interruptedBakingSpendsRealFuelCreditsOnlyAttendedWorkAndCreatesOutputOnceAcrossRecovery() {
        var original = fixture();
        var selected = materialPlan(original, 1, "invocation:original", "query:first", "event:first");
        var admitted = original.stock().apply(new ResourceAllocationChanged(original.stock().owner(), new OwnerOperationId(selected.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, 1), selected));
        var f = new Fixture(original.station(), original.installed(), admitted, original.attendance());
        var state = review(f, f.station(), f.stock(), 0, true);
        var fuel = state.pending().orElseThrow().cold().orElseThrow(); assertInstanceOf(StationStockUse.Fuel.class, fuel.use());
        var publisher = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, HOME);
        var loading = f.stock().apply(new ResourceStockSourceChange.BeginLoad(fuel.source(),
                new OwnerOperationId(publisher, OwnerOperationId.Kind.RESOURCE_SOURCE_LOAD, f.stock().revision() + 1), ContainerExactImage.empty(f.stock().owner(), fuel.source().container())));
        assertThrows(IllegalArgumentException.class, () -> loading.apply(fuel), "source loading cannot race a pending COLD station debit");
        var stock = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(f.stock().apply(ResourceStockCodec.event(ResourceStockCodec.event(fuel)))));
        assertEquals(1, stock.resources().totalQuantity(HOME, "minecraft:coal")); assertEquals(0, stock.resources().totalQuantity(HOME, FoodCatalog.BREAD));
        state = review(f, state, stock, 1, true); assertTrue(state.pending().isEmpty());
        state = review(f, state, stock, 2, true); state = review(f, state, stock, 22, false);
        long work = state.machine().operation().orElseThrow().progress().orElseThrow().completedMilliWork();
        assertEquals(21_000, work, "observed attendance starts with confirmed ignition at tick 1 and ends at tick 22");
        state = review(f, state, stock, 200, false); assertEquals(work, state.machine().operation().orElseThrow().progress().orElseThrow().completedMilliWork());
        assertEquals(1, stock.resources().totalQuantity(HOME, "minecraft:coal"));
        for (long tick = 201; state.pending().isEmpty() && tick < 2000; tick += 20) state = review(f, state, stock, tick, true);
        var recipe = state.pending().orElseThrow().cold().orElseThrow(); assertInstanceOf(StationStockUse.Recipe.class, recipe.use());
        recipe.use().validate(RULES.production(), RULES.workCatalog(), stock.resources());
        stock = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(stock.apply(ResourceStockCodec.event(ResourceStockCodec.event(recipe)))));
        assertEquals(3, stock.resources().totalQuantity(HOME, "minecraft:wheat")); assertEquals(1, stock.resources().totalQuantity(HOME, FoodCatalog.BREAD)); assertSame(stock, stock.apply(recipe));
        assertEquals(Map.of("event:first", 1L), stock.allocations().materialProgress().fulfilled(), "only the actual one-loaf operation fulfills the selected two-loaf tranche");
        assertEquals(1, stock.allocations().materialProgress().receipts().size());
        var refined = materialPlan(f, 2, "invocation:original", "query:expanded", "event:renumbered");
        stock = stock.apply(new ResourceAllocationChanged(stock.owner(), new OwnerOperationId(refined.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, 2), refined));
        stock = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(stock));
        assertEquals(Map.of("event:renumbered", 1L), stock.allocations().materialProgress().fulfilled(), "event expansion preserves physical fulfillment, not old event ordinals");
        assertSame(stock, stock.apply(recipe), "redelivery after refinement cannot credit the predecessor twice");
        var fresh = materialPlan(f, 3, "invocation:new", "query:new", "event:new");
        var freshStock = stock.apply(new ResourceAllocationChanged(stock.owner(), new OwnerOperationId(fresh.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, 3), fresh));
        assertTrue(freshStock.allocations().materialProgress().fulfilled().isEmpty(), "a new capture cannot spend old fulfillment as new production");
        state = review(f, state, stock, 2000, true); assertTrue(state.machine().operation().orElseThrow().transformed()); assertTrue(state.pending().isEmpty());
        assertSame(state, review(f, state, stock, 2100, true), "occupied output waits for real collection, never creates another product");
    }
    private static ProductionStationReview.Attendance deadAttendance(Fixture f) {
        var original = f.attendance(); var body = original.body();
        var bounds = new WorldBounds(-16, -16, 32, 32); var id = new ActorBodyId(ACTOR, 1);
        body = body.apply(new ActorBodyOwnerEvent(body.body().owner(), UUID.randomUUID(), body.sequence(),
                new ActorBodyOwnerEvent.Prepared(id)), bounds);
        var at = body.body().location();
        body = body.apply(new ActorBodyOwnerEvent(body.body().owner(), UUID.randomUUID(), body.sequence(),
                new ActorBodyOwnerEvent.Observed(new ActorBodyPresent(id, at.body(), at.condition().health(),
                        at.body(), at.condition().health(), Optional.empty(), Optional.empty()))), bounds);
        var death = new ActorBodyDied(id, at.body(), at.condition().health(), Optional.empty(),
                original.authority().current().map(ResidentAuthorityState.Grant::execution), "test:station-worker-death");
        body = body.apply(new ActorBodyOwnerEvent(body.body().owner(), UUID.randomUUID(), body.sequence(),
                new ActorBodyOwnerEvent.Observed(death)), bounds);
        var authority = original.authority().died(new ResidentDeathNotice(original.authority().owner(),
                body.body().owner(), body.sequence(), death.body()));
        return new ProductionStationReview.Attendance(authority, body, false, original.speedPermille());
    }

    @Test void workerDeathCancelsUnfinishedStationWorkWithoutRequestingMaterialConsumption() {
        var f = fixture(); var dead = deadAttendance(f);
        assertFalse(dead.authority().alive());
        var change = ProductionStationReview.review(f.station(), f.stock(), Optional.of(dead), f.installed(),
                RULES.production(), RULES.workCatalog(), RULES.tools(), 1).orElseThrow();
        var cancelled = ProductionStationOwnerCodec.snapshot(ProductionStationOwnerCodec.snapshot(
                ProductionStationOwnerCodec.event(ProductionStationOwnerCodec.event(change)).apply(f.station())));
        assertTrue(cancelled.machine().operation().isEmpty());
        assertTrue(cancelled.worker().isEmpty());
        assertTrue(cancelled.pending().isEmpty(), "death before a material effect cannot request a stock debit");
        assertTrue(ProductionStationReview.review(cancelled, f.stock(), Optional.of(dead), f.installed(),
                RULES.production(), RULES.workCatalog(), RULES.tools(), 2).isEmpty());
    }

    @Test void nativeRecipeKeepsUnconsumedInputAndRequiresItsCompleteActualPortBeforeImage() {
        var f = fixture(); var operation = f.station().machine().operation().orElseThrow();
        var recipe = RULES.production().require(operation.recipeId());
        long required = RULES.workCatalog().require(FoodCatalog.BREAD, WorkOperation.PRODUCE).workUnits();
        operation = operation.withProgress(WorkProgress.pending(required, 0).resume(0, 1000, required).pause(required));
        var input = f.stock().resources().accounts().get(((ProductionOperation.FungibleInput) operation.inputCustody()).accountId());
        var second = new SubjectId(WHEAT.value() + "-second");
        var consumed = Map.of(WHEAT, 2, second, 1);
        operation = new ProductionOperation(operation.id(), operation.stationId(), operation.orderId(), operation.recipeId(),
                new ProductionOperation.FungibleInput(input.id(), consumed, Map.of()), operation.outputId(),
                operation.inputQuantity(), operation.outputQuantity(), operation.progress(), operation.transformed(),
                operation.initiator(), operation.attendance(), operation.intent());
        var lots = new HashMap<>(f.stock().resources().lots());
        lots.put(WHEAT, new ResourceLot(WHEAT, HOME, "minecraft:wheat", 2, "first-harvest", List.of()));
        lots.put(second, new ResourceLot(second, HOME, "minecraft:wheat", 4, "second-harvest", List.of()));
        var accounts = new HashMap<>(f.stock().resources().accounts());
        accounts.put(input.id(), new CustodyAccount(input.id(), input.custody(), Map.of(WHEAT, 2, second, 4), Map.of()));
        var resources = new FungibleResourceLedger(lots, f.stock().resources().claims(), accounts, f.stock().resources().bindings());
        var output = new ResourceLot(operation.outputId(), HOME, FoodCatalog.BREAD, recipe.outputForInput(3), "recipe:" + recipe.id().value(), List.of(WHEAT, second));
        for (var unfinished : List.of(WorkProgress.pending(required, 0),
                WorkProgress.pending(required, 0).resume(0, 1000, required).pause(required - 1))) {
            var incomplete = operation.withProgress(unfinished);
            assertThrows(IllegalArgumentException.class, () -> new StationStockUse.Recipe(
                    f.station().owner(), f.station().station(), accounts.get(input.id()), incomplete, output),
                    "only a completed retained work cycle can authorize a material transformation");
        }
        var use = new StationStockUse.Recipe(f.station().owner(), f.station().station(), accounts.get(input.id()), operation, output);
        var address = new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(f.station().station().containerId(), 0));
        var binding = new PhysicalStackBinding(new SubjectId("binding:input"), input.id(), address, 1, "minecraft:wheat", Map.of(WHEAT, 2, second, 4), Map.of());
        var previous = new SubjectId("lot:previous-bread");
        var outputAccount = new CustodyAccount(use.outputAccount(), use.outputCustody(), Map.of(previous, 2), Map.of());
        var priorLedger = resources.issue(new ResourceLot(previous, HOME, FoodCatalog.BREAD, 2, "earned", List.of()), outputAccount);
        var outputAddress = new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(f.station().station().containerId(), 1));
        var outputBinding = new PhysicalStackBinding(new SubjectId("binding:previous-output"), outputAccount.id(), outputAddress, 1, FoodCatalog.BREAD, Map.of(previous, 2), Map.of());
        var bound = priorLedger.rebind(input.id(), 1, List.of(binding)).rebind(outputAccount.id(), 1, List.of(outputBinding));
        var effect = new StationStockNative(use, new ResourceStockLayout.Container(f.stock().owner(), (ResourceCustody.Container) input.custody(), f.installed().custody()), List.of(binding, outputBinding));
        var swappedInput = new PhysicalStackBinding(binding.id(), binding.accountId(), outputAddress,
                binding.authorityEpoch(), binding.itemKind(), binding.lotQuantities(), binding.claimQuantities());
        var swappedOutput = new PhysicalStackBinding(outputBinding.id(), outputBinding.accountId(), address,
                outputBinding.authorityEpoch(), outputBinding.itemKind(), outputBinding.lotQuantities(), outputBinding.claimQuantities());
        assertThrows(IllegalArgumentException.class, () -> new StationStockNative(use, effect.authority(), List.of(swappedInput, swappedOutput)),
                "retained account IDs cannot authorize swapping the physical input and output ports");
        var forgedOutput = new ResourceLot(output.id(), output.economicOwnerId(), "minecraft:cobblestone",
                output.quantity(), output.provenance(), output.lineage());
        var forgedUse = new StationStockUse.Recipe(use.producer(), use.station(), use.expected(), use.operation(), forgedOutput);
        assertThrows(IllegalArgumentException.class, () -> forgedUse.validate(RULES.production(), RULES.workCatalog(), bound),
                "the same completed operation and lineage cannot authorize another product");
        use.validate(RULES.production(), RULES.workCatalog(), bound);
        assertEquals(Set.of(new FungiblePhysicalObservation.Stack(address, "minecraft:wheat", 3), new FungiblePhysicalObservation.Stack(
                new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(f.station().station().containerId(), 1)), FoodCatalog.BREAD, 3)), Set.copyOf(effect.after()));
        var hot = io.farfrontier.palemirror.frontier.v3.model.OwnedStockFixtures.fresh(f.stock().owner(), bound, f.stock().controllers());
        var material = materialPlan(f, 1, "invocation:native", "query:native", "event:native");
        hot = hot.apply(new ResourceAllocationChanged(hot.owner(), new OwnerOperationId(material.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, 1), material));
        var prepared = hot.prepareNative(UUID.randomUUID(), effect, "a".repeat(64), hot.nativeEffects().admitted());
        assertEquals(prepared, ResourceStockCodec.event(ResourceStockCodec.event(prepared)), "complete station use survives stock event recovery");
        var expected = new OwnerNativeEffectDependency(hot.owner(), prepared.intentId(), effect, OwnerNativeEffectDependency.Phase.TERMINAL);
        assertEquals(ResourceStockNativeResponses.Outcome.NOT_ADMITTED, ResourceStockNativeResponses.observe(expected, hot));
        assertFalse(ResourceStockNativeResponses.ready(expected, hot));
        hot = hot.apply(prepared);
        var admitted = hot;
        assertTrue(hot.allocations().materialProgress().fulfilled().isEmpty(), "native preview is not actual predecessor output");
        assertFalse(ResourceStockNativeResponses.ready(expected, hot), "an admitted native effect is not terminal");
        var changedIdentity = new OwnerNativeEffectDependency(hot.owner(), prepared.intentId(),
                new StationStockNative(use, effect.authority(), List.of(outputBinding, binding)), OwnerNativeEffectDependency.Phase.TERMINAL);
        assertThrows(IllegalArgumentException.class, () -> ResourceStockNativeResponses.observe(changedIdentity, admitted));
        var physicalOwner = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, HOME);
        var observed = new ResourceStockNativeChange.Observed(prepared, new OwnerOperationId(physicalOwner, OwnerOperationId.Kind.RESOURCE_NATIVE_OUTCOME, prepared.operation().sequence()),
                ResourceStockChange.Outcome.APPLIED, UUID.randomUUID(), prepared.fingerprint());
        var closed = new ResourceStockNativeChange.Closed(observed, new OwnerOperationId(physicalOwner, OwnerOperationId.Kind.RESOURCE_NATIVE_CLOSED, prepared.operation().sequence()));
        var ambiguous = new ResourceStockNativeChange.Observed(prepared, observed.operation(), ResourceStockChange.Outcome.AMBIGUOUS,
                observed.nativeTicket(), observed.nativeFingerprint());
        hot = hot.apply(ambiguous);
        assertTrue(hot.allocations().materialProgress().fulfilled().isEmpty(), "ambiguous physical outcome must not fulfill selected work");
        assertFalse(ResourceStockNativeResponses.ready(expected, hot), "an unresolved physical observation must remain parked");
        hot = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(hot.apply(observed).apply(closed)));
        assertEquals(ResourceStockNativeResponses.Outcome.APPLIED, ResourceStockNativeResponses.observe(expected, hot));
        assertEquals(Map.of("event:native", 1L), hot.allocations().materialProgress().fulfilled());
        var pendingMachine = new ProductionStationOwnerState(f.station().owner(), HOME, f.station().station(), f.station().revision(),
                f.station().machine().replace(f.station().machine().operation().orElseThrow(), operation), f.station().worker(),
                Optional.of(new ProductionStationOwnerState.Effect(prepared.intentId(), use, Optional.empty(), Optional.of(effect), false)), required);
        assertFalse(pendingMachine.adopted(prepared.intentId(), use));
        var dead = deadAttendance(f);
        for (var unresolved : List.of(admitted, admitted.apply(ambiguous), admitted.apply(observed))) {
            var retained = ProductionStationOwnerCodec.snapshot(ProductionStationOwnerCodec.snapshot(pendingMachine));
            assertTrue(ProductionStationReview.review(retained, unresolved, Optional.of(dead), f.installed(),
                    RULES.production(), RULES.workCatalog(), RULES.tools(), required).isEmpty(),
                    "death cannot abandon an admitted, ambiguous or APPLIED-but-not-Closed native effect");
            assertFalse(retained.machine().operation().orElseThrow().transformed());
        }
        var afterDeath = ProductionStationReview.review(pendingMachine, hot, Optional.of(dead), f.installed(),
                RULES.production(), RULES.workCatalog(), RULES.tools(), required).orElseThrow().apply(pendingMachine);
        assertTrue(afterDeath.adopted(prepared.intentId(), use));
        assertTrue(afterDeath.machine().operation().orElseThrow().transformed());
        assertTrue(ProductionStationReview.review(afterDeath, hot, Optional.of(dead), f.installed(),
                RULES.production(), RULES.workCatalog(), RULES.tools(), required + 1).isEmpty(),
                "the exact result is adopted once while awaiting stock receipt release");
        var adopted = review(f, pendingMachine, hot, required, false);
        assertTrue(adopted.adopted(prepared.intentId(), use)); assertTrue(adopted.machine().operation().orElseThrow().transformed());
        assertEquals(closed, hot.nativeEffects().closed().get(prepared.operation().sequence()), "consumer adoption precedes resource receipt release");
        var released = new OwnerNativeEffectDependency(hot.owner(), prepared.intentId(), effect, OwnerNativeEffectDependency.Phase.RELEASED);
        assertFalse(ResourceStockNativeResponses.ready(released, hot));
        hot = hot.apply(new ResourceStockNativeChange.Acknowledged(closed, new OwnerOperationId(physicalOwner,
                OwnerOperationId.Kind.RESOURCE_NATIVE_ACKNOWLEDGED, prepared.operation().sequence())));
        assertTrue(ResourceStockNativeResponses.ready(released, hot));
        assertEquals(ResourceStockNativeResponses.Outcome.NOT_ADMITTED, ResourceStockNativeResponses.observe(expected, hot), "removed receipt cannot retrospectively prove application");
        assertTrue(review(f, adopted, hot, required + 1, false).pending().isEmpty());
        var releasedAfterDeath = ProductionStationReview.review(afterDeath, hot, Optional.of(dead), f.installed(),
                RULES.production(), RULES.workCatalog(), RULES.tools(), required + 1).orElseThrow().apply(afterDeath);
        assertTrue(releasedAfterDeath.pending().isEmpty());
        assertEquals(afterDeath.machine(), releasedAfterDeath.machine(), "receipt release cannot repeat or undo the completed transformation");
        var unused = new ResourceStockNativeChange.UnusedBeforeNative(prepared, new OwnerOperationId(prepared.target(),
                OwnerOperationId.Kind.RESOURCE_NATIVE_UNUSED, prepared.operation().sequence()));
        var notApplied = admitted.apply(unused);
        assertTrue(notApplied.allocations().materialProgress().fulfilled().isEmpty(), "cancelled native preparation creates no material fulfillment");
        assertEquals(ResourceStockNativeResponses.Outcome.NOT_APPLIED, ResourceStockNativeResponses.observe(expected, notApplied));
        assertTrue(ResourceStockNativeResponses.ready(expected, notApplied));
        assertFalse(review(f, pendingMachine, notApplied, required, false).machine().operation().orElseThrow().transformed());
        assertEquals(consumed, ((ProductionOperation.FungibleInput) use.operation().inputCustody()).lots());
        var retainedImage = effect.after();
        var next = effect.apply(f.stock().owner(), bound);
        assertEquals(retainedImage, effect.after(), "an APPLIED stock publication cannot rebuild the physical result from consumed inputs");
        assertEquals(3, next.totalQuantity(HOME, "minecraft:wheat")); assertEquals(3, next.totalQuantity(HOME, FoodCatalog.BREAD));
        assertEquals(Map.of(second, 3), next.accounts().get(input.id()).lotQuantities(),
                "one native recipe consumes its exact allocation across both input lots");
        assertEquals(List.of(WHEAT, second), next.lots().get(output.id()).lineage());
        assertEquals(Map.of(previous, 2, output.id(), 1), next.accounts().get(use.outputAccount()).lotQuantities());
        assertThrows(IllegalArgumentException.class, () -> effect.requirePreimage(f.stock().owner(), bound.releaseBindings(outputAccount.id(), 1)), "an unbound output is not an empty physical slot");
        assertThrows(IllegalArgumentException.class, () -> effect.apply(f.stock().owner(), next));
        assertThrows(IllegalArgumentException.class, () -> effect.requirePreimage(f.stock().owner(), f.stock().resources()));
        assertThrows(IllegalArgumentException.class, () -> new StationStockNative(use, effect.authority(), List.of(
                new PhysicalStackBinding(binding.id(), binding.accountId(), binding.address(), 2, binding.itemKind(), binding.lotQuantities(), Map.of()))));
    }
    @Test void displacementBeforeOrDuringAProductionLoanRestoresItsRouteAndReleasesAccessAcrossRecovery() {
        var f = fixture(); var spec = f.station().station(); var operation = f.station().machine().operation().orElseThrow();
        var grant = f.station().worker().orElseThrow(); var depot = new SubjectId("container:producer-depot"); var depotAccount = ContainerResourceAccounts.id(new ResourceCustody.Container(depot));
        var input = (ProductionOperation.FungibleInput) operation.inputCustody(); var pocket = new SubjectId("custody:producer-carried"); var outputPocket = new SubjectId("custody:producer-output");
        var contact = new SurfaceAnchor(new BlockPosition(-4, 64, 0)); var slot = new ActorItemSlot.Pocket(0);
        var take = new ActorContainerItemOrder(grant.execution().activityOwnerId(), ACTOR, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(depotAccount, new ResourceCustody.Container(depot), pocket, new ResourceCustody.Actor(ACTOR), Optional.empty(), "minecraft:wheat", Map.of(WHEAT, 3)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(depot), contact, slot, 2, 1);
        var place = new ActorContainerItemOrder(take.ownerId(), ACTOR, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(pocket, new ResourceCustody.Actor(ACTOR), input.accountId(), spec.custody(ActorContainerItemOrder.StationPort.INPUT), Optional.empty(), "minecraft:wheat", Map.of(WHEAT, 3)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(spec, ActorContainerItemOrder.StationPort.INPUT), spec.workerStation(), slot, 4, 1);
        var output = spec.custody(ActorContainerItemOrder.StationPort.OUTPUT);
        var collect = new ActorContainerItemOrder(take.ownerId(), ACTOR, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(ContainerResourceAccounts.id(output), output, outputPocket, new ResourceCustody.Actor(ACTOR), Optional.empty(), FoodCatalog.BREAD, Map.of(operation.outputId(), 1)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(spec, ActorContainerItemOrder.StationPort.OUTPUT), spec.workerStation(), slot, 12, 1);
        var deliver = new ActorContainerItemOrder(take.ownerId(), ACTOR, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(outputPocket, new ResourceCustody.Actor(ACTOR), depotAccount, new ResourceCustody.Container(depot), Optional.empty(), FoodCatalog.BREAD, Map.of(operation.outputId(), 1)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(depot), contact, slot, 14, 1);
        var initial = f.stock().resources().transferToNewAccount(input.accountId(), new CustodyAccount(depotAccount, new ResourceCustody.Container(depot), Map.of(WHEAT, 3), Map.of()));
        var permissions = new ResidentWorkPermissions(Map.of(ResidentWorkKind.PRODUCTION, Set.of(ACTOR)));
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME), permissions);
        for (var phase : List.of(HouseholdProductionJob.Phase.TAKE, HouseholdProductionJob.Phase.PLACE)) {
            var ledger = phase == HouseholdProductionJob.Phase.TAKE ? initial : initial.transferActorOrderCold(take);
            var stock = ResourceStockState.fresh(f.stock().owner(), ledger, f.stock().controllers(),
                    ResourceStockSources.fresh(List.of(ResourceStockSource.fresh(f.stock().owner(), spec.containerId()), ResourceStockSource.fresh(f.stock().owner(), depot))));
            var job = new HouseholdProductionJob(grant.request(), spec, operation, List.of(new HouseholdProductionJob.Trip(take, place)), new HouseholdProductionJob.Trip(collect, deliver),
                    SettlementActivityState.Stage.ACTIVE, 0, phase, contact, Optional.empty(), 0, 1, Optional.empty());
            var person = new SettlementActivityState.Person(ResidentNutrition.nourishedAtTick(0, RULES.residentLife()), ResidentStarvation.NONE, Optional.empty(), 0, Optional.of(job));
            var home = new SettlementActivityState(HOUSE, 0, Map.of(ACTOR, person), Optional.empty());
            var away = new SurfaceAnchor(job.target().support().offset(2, 0, 0)); var physical = f.attendance().body().body().owner();
            var body = new ActorBodyOwnerState(new ActorBodyState(physical, ActorLocation.standingOn(away, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
            var cold = new ResourceStockColdChange.Actor(body, new ActorBodyTravel.Vacancy(physical, ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
            var parameters = new SettlementProductionReview.Input(person, f.attendance().authority(), body, stock, economy, Optional.of(f.station()),
                    Optional.empty(), Optional.empty(), Optional.of(cold), Optional.empty(), Optional.empty(), Optional.empty(), false, 1);
            var moved = SettlementProductionReview.review(home, parameters).orElseThrow().apply(home);
            assertEquals(phase == HouseholdProductionJob.Phase.TAKE ? HouseholdProductionJob.Phase.TO_SOURCE : HouseholdProductionJob.Phase.TO_DESTINATION,
                    moved.people().get(ACTOR).production().orElseThrow().phase());
            var loan = new ResourceStockChange.Borrow(stock.owner(), new OwnerOperationId(HOUSE, OwnerOperationId.Kind.RESOURCE_BORROW, 1), HOUSE, grant);
            stock = stock.apply(loan); home = new SettlementActivityState(HOUSE, 0, Map.of(ACTOR, person), Optional.of(new SettlementActivityState.StockUse(ACTOR, loan)));
            parameters = new SettlementProductionReview.Input(person, f.attendance().authority(), body, stock, economy, Optional.of(f.station()),
                    Optional.empty(), Optional.empty(), Optional.of(cold), Optional.empty(), Optional.empty(), Optional.empty(), false, 1);
            var change = SettlementProductionReview.review(home, parameters).orElseThrow();
            var recovered = SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(SettlementActivityCodec.event(SettlementActivityCodec.event(change)).apply(home)));
            var release = assertInstanceOf(ResourceStockChange.Release.class, recovered.stock().orElseThrow().request());
            var released = stock.apply(release); assertFalse(released.access().containsKey(HOUSE)); assertEquals(ledger, released.resources());
            assertEquals(moved.people().get(ACTOR).production(), recovered.people().get(ACTOR).production());
        }
    }

    @Test void refusedAttendanceParksExactRecipeAcrossRecoveryAndAnotherWorkerCompletesOnce() {
        var f = fixture();
        var station = f.station(); var stock = f.stock(); var original = station.machine().operation().orElseThrow();
        long tick = 0;
        for (; tick < 80; tick++) {
            station = review(f, station, stock, tick, true);
            if (station.pending().isPresent()) stock = stock.apply(station.pending().orElseThrow().cold().orElseThrow());
            var work = station.machine().operation().orElseThrow().progress();
            if (station.pending().isEmpty() && work.filter(value -> value.completedMilliWork() > 0 && !value.complete()).isPresent()) break;
        }
        assertTrue(tick < 80); var current = station; var oldWorker = station.worker().orElseThrow();
        var origin = SurfaceAnchor.at(100, 64, 0);
        var body = new ActorBodyOwnerState(new ActorBodyState(f.attendance().body().body().owner(),
                ActorLocation.standingOn(origin, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
        var job = new HouseholdProductionJob(oldWorker.request(), station.station(), original, List.of(), new HouseholdProductionJob.StationOutput(original.outputId()),
                SettlementActivityState.Stage.ACTIVE, 0, HouseholdProductionJob.Phase.WORK, origin, Optional.empty(), 0, 1, Optional.empty());
        var home = productionHome(job);
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME), new ResidentWorkPermissions(Map.of(ResidentWorkKind.PRODUCTION, Set.of(ACTOR))));
        var refusal = new ActivityRouteRefusal(oldWorker, job.movementOrder(), origin,
                io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.NO_PATH);
        var in = new SettlementProductionReview.Input(home.people().get(ACTOR), f.attendance().authority(), body, stock, economy, Optional.of(station),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, tick,
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.of(new SettlementProductionReview.ApproachRecovery(refusal, Optional.empty())));
        home = SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(SettlementProductionReview.review(home, in).orElseThrow().apply(home)));
        assertEquals(HouseholdProductionJob.Phase.PARKING, home.people().get(ACTOR).production().orElseThrow().phase());
        var awaiting = new SettlementProductionReview.Input(home.people().get(ACTOR), f.attendance().authority(), body, stock, economy, Optional.of(station),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, tick);
        assertTrue(SettlementProductionReview.review(home, awaiting).isEmpty());
        var parkedEvent = station.parked(oldWorker, original, tick);
        station = ProductionStationOwnerCodec.snapshot(ProductionStationOwnerCodec.snapshot(ProductionStationOwnerCodec.event(ProductionStationOwnerCodec.event(parkedEvent)).apply(station)));
        assertTrue(station.worker().isEmpty()); assertEquals(current.machine().combustion(), station.machine().combustion());
        var paused = station.machine().operation().orElseThrow();
        assertTrue(paused.samePlan(original));
        assertEquals(current.machine().operation().orElseThrow().progress().orElseThrow().pause(tick), paused.progress().orElseThrow());
        assertFalse(paused.progress().orElseThrow().running());
        var parkedInput = new SettlementProductionReview.Input(home.people().get(ACTOR), f.attendance().authority(), body, stock, economy, Optional.of(station),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, tick + 1);
        assertEquals(SettlementActivityState.Stage.RELEASING, SettlementProductionReview.review(home, parkedInput).orElseThrow().person().production().orElseThrow().stage());

        var other = new SubjectId("resident:other-baker"); var authorityOwner = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.ACTOR_EXECUTION, other);
        var request = new ResidentAuthorityChange.Acquire(authorityOwner, new OwnerOperationId(HOUSE, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                oldWorker.request().activity(), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var authority = ResidentAuthorityState.vacant(authorityOwner, Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION))).opened(request).completed();
        var newcomer = authority.current().orElseThrow();
        long resumeAt = tick + 40;
        station = review(f, station, stock, resumeAt, false);
        assertEquals(paused.progress().orElseThrow().completedMilliWork(), station.machine().operation().orElseThrow().progress().orElseThrow().completedMilliWork());
        var ready = station;
        assertThrows(IllegalArgumentException.class, () -> ready.resumed(RULES.production(), original, oldWorker, OptionalLong.of(current.revision()), resumeAt),
                "old Start cannot reacquire the detached worker relationship");
        assertTrue(StationSupplyPlanning.parkedReady(RULES, station, stock, 1000, resumeAt));
        station = station.resumed(RULES.production(), original, newcomer, OptionalLong.of(station.revision()), resumeAt).apply(station);
        assertEquals(Optional.of(newcomer), station.worker());
        var otherBody = new ActorBodyOwnerState(new ActorBodyState(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, other),
                ActorLocation.standingOn(station.station().workerStation(), ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
        var reappointed = new Fixture(station, f.installed(), stock, new ProductionStationReview.Attendance(authority, otherBody, true, 1000));
        int recipeEffects = 0;
        for (long at = resumeAt; at < resumeAt + 2000; at++) {
            station = review(reappointed, station, stock, at, true);
            if (station.pending().isPresent()) {
                var effect = station.pending().orElseThrow();
                if (effect.use() instanceof StationStockUse.Recipe) recipeEffects++;
                stock = stock.apply(effect.cold().orElseThrow());
            }
            if (station.machine().operation().filter(ProductionOperation::transformed).isPresent()) break;
        }
        assertEquals(1, recipeEffects);
        assertEquals(1, stock.resources().totalQuantity(HOME, FoodCatalog.BREAD));
        assertEquals(3, stock.resources().totalQuantity(HOME, "minecraft:wheat"));
        assertTrue(station.machine().operation().orElseThrow().samePlan(original));
    }

    @Test void unreachableLoadedProductionDeliveryRetainsExactCargoUntilWarehouseAcknowledgesIt() {
        var f = fixture(); var spec = f.station().station(); var operation = f.station().machine().operation().orElseThrow();
        var grant = f.station().worker().orElseThrow(); var depot = new SubjectId("container:producer-depot"); var depotAccount = ContainerResourceAccounts.id(new ResourceCustody.Container(depot));
        var input = (ProductionOperation.FungibleInput) operation.inputCustody(); var pocket = new SubjectId("custody:producer-carried"); var outputPocket = new SubjectId("custody:producer-output");
        var contact = new SurfaceAnchor(new BlockPosition(-4, 64, 0)); var slot = new ActorItemSlot.Pocket(0);
        var take = new ActorContainerItemOrder(grant.execution().activityOwnerId(), ACTOR, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(depotAccount, new ResourceCustody.Container(depot), pocket, new ResourceCustody.Actor(ACTOR), Optional.empty(), "minecraft:wheat", Map.of(WHEAT, 3)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(depot), contact, slot, 2, 1);
        var place = new ActorContainerItemOrder(take.ownerId(), ACTOR, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(pocket, new ResourceCustody.Actor(ACTOR), input.accountId(), spec.custody(ActorContainerItemOrder.StationPort.INPUT), Optional.empty(), "minecraft:wheat", Map.of(WHEAT, 3)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(spec, ActorContainerItemOrder.StationPort.INPUT), spec.workerStation(), slot, 4, 1);
        var output = spec.custody(ActorContainerItemOrder.StationPort.OUTPUT);
        var collect = new ActorContainerItemOrder(take.ownerId(), ACTOR, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(ContainerResourceAccounts.id(output), output, outputPocket, new ResourceCustody.Actor(ACTOR), Optional.empty(), FoodCatalog.BREAD, Map.of(operation.outputId(), 1)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(spec, ActorContainerItemOrder.StationPort.OUTPUT), spec.workerStation(), slot, 12, 1);
        var deliver = new ActorContainerItemOrder(take.ownerId(), ACTOR, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(outputPocket, new ResourceCustody.Actor(ACTOR), depotAccount, new ResourceCustody.Container(depot), Optional.empty(), FoodCatalog.BREAD, Map.of(operation.outputId(), 1)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(depot), contact, slot, 14, 1);
        var initial = f.stock().resources().transferToNewAccount(input.accountId(), new CustodyAccount(depotAccount, new ResourceCustody.Container(depot), Map.of(WHEAT, 3), Map.of()));
        var permissions = new ResidentWorkPermissions(Map.of(ResidentWorkKind.PRODUCTION, Set.of(ACTOR)));
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME), permissions);
        var loaded = initial.transferActorOrderCold(take);
        var stock = ResourceStockState.fresh(f.stock().owner(), loaded, f.stock().controllers(),
                ResourceStockSources.fresh(List.of(ResourceStockSource.fresh(f.stock().owner(), spec.containerId()), ResourceStockSource.fresh(f.stock().owner(), depot))));
        var job = new HouseholdProductionJob(grant.request(), spec, operation, List.of(new HouseholdProductionJob.Trip(take, place)), new HouseholdProductionJob.Trip(collect, deliver),
                SettlementActivityState.Stage.ACTIVE, 0, HouseholdProductionJob.Phase.TO_DESTINATION, contact, Optional.empty(), 0, 1, Optional.empty());
        var home = productionHome(job);
        // FORMAT 13's record ended immediately before the new absent return
        // field; FORMAT 15 adds the absent fatigue and sleep. This single-person, no-stock fixture has exactly that suffix.
        byte[] currentSnapshot = SettlementActivityCodec.snapshot(home);
        byte[] oldSnapshot = Arrays.copyOf(currentSnapshot, currentSnapshot.length - 3);
        oldSnapshot[0] = 13;
        assertEquals(home, SettlementActivityCodec.snapshot(oldSnapshot));
        var oldChange = new SettlementActivityState.Changed(home.revision(), ACTOR, home.people().get(ACTOR), Optional.empty());
        byte[] currentEvent = SettlementActivityCodec.event(oldChange);
        byte[] oldEvent = Arrays.copyOf(currentEvent, currentEvent.length - 3);
        oldEvent[0] = 13;
        assertEquals(oldChange, SettlementActivityCodec.event(oldEvent));

        var physical = f.attendance().body().body().owner();
        var body = new ActorBodyOwnerState(new ActorBodyState(physical, ActorLocation.standingOn(contact, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
        var actor = new ResourceStockColdChange.Actor(body, new ActorBodyTravel.Vacancy(physical, ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
        var refusal = new ActivityRouteRefusal(grant, job.movementOrder(), contact,
                io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.NO_PATH);
        var emptyJob = job.active(HouseholdProductionJob.Phase.TO_SOURCE, 0, 1);
        var emptyHome = productionHome(emptyJob);
        var emptyStock = ResourceStockState.fresh(stock.owner(), initial, stock.controllers(), stock.sources());
        var away = SurfaceAnchor.at(100, 64, 1);
        var awayBody = new ActorBodyOwnerState(new ActorBodyState(physical, ActorLocation.standingOn(away, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
        var emptyRefusal = new ActivityRouteRefusal(grant, emptyJob.movementOrder(), away,
                io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteResult.Status.NO_PATH);
        var emptyInput = new SettlementProductionReview.Input(emptyHome.people().get(ACTOR), f.attendance().authority(), awayBody, emptyStock, economy, Optional.of(f.station()),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, 2,
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.of(new SettlementProductionReview.ApproachRecovery(emptyRefusal, Optional.empty())));
        assertEquals(SettlementActivityState.Stage.RELEASING, SettlementProductionReview.review(emptyHome, emptyInput).orElseThrow().person().production().orElseThrow().stage());
        var partialStock = ResourceStockState.fresh(stock.owner(), loaded.destroy(pocket, Map.of(WHEAT, 1), Map.of()), stock.controllers(), stock.sources());
        var partialInput = new SettlementProductionReview.Input(home.people().get(ACTOR), f.attendance().authority(), body, partialStock, economy, Optional.of(f.station()),
                Optional.empty(), Optional.empty(), Optional.of(actor), Optional.empty(), Optional.empty(), Optional.empty(), false, 2);
        var remaining = SettlementProductionReview.review(home, partialInput).orElseThrow().person().production().orElseThrow();
        assertEquals(Map.of(WHEAT, 2), ((ActorContainerItemOrder.Portion.Fungible) remaining.movingMaterial().portion()).lotQuantities());
        assertEquals(job.admission(), remaining.admission());
        assertEquals(take, remaining.materials().getFirst().take(), "a partial remaining load cannot require another take");
        var recovery = new SettlementProductionReview.ApproachRecovery(refusal, Optional.empty());
        var alternative = ProductionInteractionStations.potential(spec, UnitNavigationProfile.VILLAGER).stream()
                .filter(point -> !point.equals(spec.workerStation())).findFirst().orElseThrow();
        var alternate = new SettlementProductionReview.Input(home.people().get(ACTOR), f.attendance().authority(), body, stock, economy, Optional.of(f.station()),
                Optional.empty(), Optional.empty(), Optional.of(actor), Optional.empty(), Optional.empty(), Optional.empty(), false, 1,
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.of(new SettlementProductionReview.ApproachRecovery(refusal, Optional.of(alternative))));
        var revised = SettlementProductionReview.review(home, alternate).orElseThrow().person().production().orElseThrow();
        assertEquals(alternative, revised.target()); assertEquals(job.admission(), revised.admission());
        assertEquals(job.originalPlacement().portion(), revised.originalPlacement().portion());

        var in = new SettlementProductionReview.Input(home.people().get(ACTOR), f.attendance().authority(), body, stock, economy, Optional.of(f.station()),
                Optional.empty(), Optional.empty(), Optional.of(actor), Optional.empty(), Optional.empty(), Optional.empty(), false, 1,
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(recovery));
        var change = SettlementProductionReview.review(home, in).orElseThrow();
        home = SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(SettlementActivityCodec.event(SettlementActivityCodec.event(change)).apply(home)));
        var waiting = home.people().get(ACTOR).production().orElseThrow();
        assertEquals(HouseholdProductionJob.Phase.WAITING_RETURN, waiting.phase()); assertFalse(waiting.occupiesStation());
        assertEquals(job.materials(), waiting.materials()); assertEquals(grant.request(), waiting.admission());
        assertEquals(Map.of(WHEAT, 3), stock.resources().accounts().get(pocket).lotQuantities());
        in = new SettlementProductionReview.Input(home.people().get(ACTOR), f.attendance().authority(), body, stock, economy, Optional.of(f.station()),
                Optional.empty(), Optional.empty(), Optional.of(actor), Optional.empty(), Optional.empty(), Optional.empty(), false, 2);
        assertTrue(SettlementProductionReview.review(home, in).isEmpty(), "no receiver leaves a durable loaded obligation");
        var portion = (ActorContainerItemOrder.Portion.Fungible) place.portion();
        var returned = new ActorContainerItemOrder(take.ownerId(), ACTOR, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(portion.sourceAccountId(), portion.sourceCustody(), depotAccount, new ResourceCustody.Container(depot),
                        Optional.empty(), portion.itemKind(), portion.lotQuantities()), take.containerEndpoint(), contact, slot, 6, 1);
        in = new SettlementProductionReview.Input(home.people().get(ACTOR), f.attendance().authority(), body, stock, economy, Optional.of(f.station()),
                Optional.empty(), Optional.empty(), Optional.of(actor), Optional.empty(), Optional.empty(), Optional.empty(), false, 3,
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(returned));
        home = SettlementProductionReview.review(home, in).orElseThrow().apply(home);
        assertEquals(Optional.of(returned), home.people().get(ACTOR).production().orElseThrow().materialReturn().orElseThrow().placement());
        assertEquals(job.materials(), home.people().get(ACTOR).production().orElseThrow().materials());
        for (long tick = 4; tick <= 5; tick++) {
            in = new SettlementProductionReview.Input(home.people().get(ACTOR), f.attendance().authority(), body, stock, economy,
                    Optional.of(f.station()), Optional.empty(), Optional.empty(), Optional.of(actor), Optional.empty(), Optional.empty(), Optional.empty(), false, tick);
            home = SettlementProductionReview.review(home, in).orElseThrow().apply(home);
        }
        var access = assertInstanceOf(ResourceStockChange.Borrow.class, home.stock().orElseThrow().request());
        assertTrue(access.economicUse().isEmpty());
        stock = stock.apply(access);
        var receiver = stock.sources().containers().get(depot);
        var capacity = new ColdContainerCapacity(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, HOME), receiver, ContainerCompartmentLayout.stock(27), Set.of(0));
        var deposit = new ResourceStockColdChange.Transfer(stock.owner(), new OwnerOperationId(HOUSE, OwnerOperationId.Kind.RESOURCE_TRANSFER, 1),
                access, actor, home.people().get(ACTOR).production().orElseThrow().interaction(), receiver, Optional.of(capacity));
        in = new SettlementProductionReview.Input(home.people().get(ACTOR), f.attendance().authority(), body, stock, economy, Optional.of(f.station()),
                Optional.empty(), Optional.empty(), Optional.of(actor), Optional.of(deposit), Optional.empty(), Optional.empty(), false, 6);
        home = SettlementProductionReview.review(home, in).orElseThrow().apply(home);
        stock = stock.apply(deposit);
        assertTrue(stock.accepted(deposit));
        assertEquals(3, stock.resources().accounts().get(depotAccount).lotQuantities().get(WHEAT));
        assertFalse(stock.resources().accounts().containsKey(pocket));
        for (long tick = 7; tick <= 9; tick++) {
            in = new SettlementProductionReview.Input(home.people().get(ACTOR), f.attendance().authority(), body, stock, economy, Optional.of(f.station()),
                    Optional.empty(), Optional.empty(), Optional.of(actor), Optional.empty(), Optional.empty(), Optional.empty(), false, tick);
            home = SettlementProductionReview.review(home, in).orElseThrow().apply(home);
            if (home.stock().isPresent() && home.stock().orElseThrow().request() instanceof ResourceStockChange.Release release) stock = stock.apply(release);
        }
        assertEquals(SettlementActivityState.Stage.RELEASING, home.people().get(ACTOR).production().orElseThrow().stage());
        assertEquals(grant.execution(), home.people().get(ACTOR).production().orElseThrow().release().orElseThrow().execution());
        assertEquals(6, stock.resources().totalQuantity(HOME, "minecraft:wheat"));
        assertEquals(0, stock.resources().totalQuantity(HOME, FoodCatalog.BREAD));
    }

    @Test void aSuppliedBatchStartsOnlyTheNumberItsHeatCanFinish() {
        var f = fixture(); var spec = f.station().station();
        var registration = ((ProductionOutputAuthority.Independent) f.station().machine().outputAuthority()).world();
        var station = ProductionStationOwnerState.fresh(registration, HOME, spec);
        var recipe = RULES.production().recipes().stream().filter(value -> value.product().itemKind().equals(FoodCatalog.BREAD)).findFirst().orElseThrow();
        var order = new StationSupplyOrder(station.owner(), 1, recipe.id(), 21, Map.of("minecraft:wheat", 63), Optional.empty(), new SubjectId("lot:large-bread-batch"));
        station = station.prepared(order).apply(station);
        var input = new CustodyAccount(ContainerResourceAccounts.id(spec.custody(ActorContainerItemOrder.StationPort.INPUT)),
                spec.custody(ActorContainerItemOrder.StationPort.INPUT), Map.of(WHEAT, 63), Map.of());
        var fuel = new CustodyAccount(ContainerResourceAccounts.id(spec.custody(ActorContainerItemOrder.StationPort.FUEL)),
                spec.custody(ActorContainerItemOrder.StationPort.FUEL), Map.of(COAL, 1), Map.of());
        var lots = Map.of(WHEAT, new ResourceLot(WHEAT, HOME, "minecraft:wheat", 63, "supplied-batch", List.of()),
                COAL, new ResourceLot(COAL, HOME, "minecraft:oak_log", 1, "finite-first-fuel", List.of()));
        var resources = new FungibleResourceLedger(lots, Map.of(), Map.of(input.id(), input, fuel.id(), fuel), Map.of());
        var stock = ResourceStockState.fresh(f.stock().owner(), resources, f.stock().controllers(), f.stock().sources());
        long batchBurn = Math.multiplyExact(order.batches(), ProductionFuelPolicy.remainingBurnTicks(RULES.workCatalog(), recipe, station.machine(), 1000, 0));
        assertTrue(batchBurn > RULES.production().fuels().stream().filter(value -> value.itemKind().equals("minecraft:oak_log")).findFirst().orElseThrow().burnTicks());
        assertFalse(StationSupplyPlanning.ready(RULES, station, stock, List.of(), 1000, 0),
                "one ignitable unit is insufficient to finish even one loaf at this speed");
        var capabilities = new EnumMap<HumanCapability, Integer>(workerProfile().capabilities());
        capabilities.put(HumanCapability.INDUSTRY, 1);
        var slow = workerProfile().withCapabilities(capabilities);
        capabilities.put(HumanCapability.INDUSTRY, 100);
        var fast = new ResidentProfile(new SubjectId("resident:craftsman"), slow.householdId(), HOME,
                slow.role(), slow.name(), slow.birthTick(), slow.skills(), capabilities,
                slow.characteristics(), slow.combatStyle(), slow.combatProfile());
        assertFalse(StationSupplyPlanning.readyForStaffing(RULES, station, stock, List.of(), List.of(slow), 0, List.of()));
        assertTrue(StationSupplyPlanning.readyForStaffing(RULES, station, stock, List.of(), List.of(slow, fast), 0, List.of()),
                "a slower resident cannot hide an already fuel-backed job from the available faster baker");
        var staffing = StationSupplyPlanning.staffing(RULES, List.of(station), stock, List.of(), List.of(slow, fast), Map.of(), Set.of(), 0, 0, List.of());
        var demand = new SettlementStaffingPort.Demand(ResidentWorkKind.PRODUCTION, HumanCapability.INDUSTRY,
                staffing.target(), staffing.target(), 1, Set.of(), Set.of(), Optional.of(staffing.timeToOutput()));
        var previous = new ResidentWorkPermissions(Map.of(ResidentWorkKind.PRODUCTION, Map.of(slow.id(), 1)), Map.of());
        var workers = List.of(new SettlementStaffingPolicy.Worker(slow, true, true, true, false),
                new SettlementStaffingPolicy.Worker(fast, true, true, true, false));
        var permissions = SettlementStaffingPolicy.allocate(HOME, previous, workers, List.of(demand));
        assertEquals(Set.of(fast.id()), permissions.workers().get(ResidentWorkKind.PRODUCTION),
                "prior permission cannot hold a cold recipe when only another resident can finish it");
        var nearby = slow.withCapabilities(capabilities);
        var contact = spec.workerStation();
        var distant = SurfaceAnchor.at(contact.x() + 100, contact.y(), contact.z());
        var nearStaffing = StationSupplyPlanning.staffing(RULES, List.of(station), stock, List.of(), List.of(nearby, fast),
                Map.of(nearby.id(), contact, fast.id(), distant), Set.of(), 0, 0, List.of());
        var nearDemand = new SettlementStaffingPort.Demand(ResidentWorkKind.PRODUCTION, HumanCapability.INDUSTRY,
                nearStaffing.target(), nearStaffing.target(), 1, Set.of(), Set.of(), Optional.of(nearStaffing.timeToOutput()));
        var next = SettlementStaffingPolicy.allocate(HOME, permissions, List.of(new SettlementStaffingPolicy.Worker(nearby, true, true, true, false), workers.getLast()),
                List.of(nearDemand));
        assertEquals(Set.of(nearby.id()), next.workers().get(ResidentWorkKind.PRODUCTION),
                "walk time changes which equally capable worker can serve this supplied order first");
        var afterRelease = StationSupplyPlanning.staffing(RULES, List.of(station), stock, List.of(), List.of(nearby, fast),
                Map.of(nearby.id(), contact, fast.id(), contact), Set.of(), 0, 0, List.of(), List.of(), Map.of(nearby.id(), 1000L));
        var releaseDemand = new SettlementStaffingPort.Demand(ResidentWorkKind.PRODUCTION, HumanCapability.INDUSTRY,
                afterRelease.target(), afterRelease.target(), 1, Set.of(), Set.of(), Optional.of(afterRelease.timeToOutput()));
        assertEquals(Set.of(fast.id()), SettlementStaffingPolicy.allocate(HOME, next,
                List.of(new SettlementStaffingPolicy.Worker(nearby, true, true, true, false), workers.getLast()), List.of(releaseDemand))
                .workers().get(ResidentWorkKind.PRODUCTION), "tool return is part of completion time even for an apparently nearby worker");
        int speed = 2000;
        long heat = RULES.production().requireFuel("minecraft:oak_log").burnTicks();
        var batch = StationSupplyPlanning.suppliedBatch(RULES.workCatalog(), RULES.production(), station, stock, speed, 0).orElseThrow();
        int expected = Math.toIntExact(heat / ProductionFuelPolicy.batchBurnTicks(RULES.workCatalog(), recipe, speed));
        assertEquals(expected, batch.batches());
        assertEquals(Map.of("minecraft:wheat", expected * recipe.inputUnitsPerBatch()), batch.materials());
        var producer = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME);
        var step = new SettlementProductionPlan.Step(order.output(), station.owner(), recipe.id(), SettlementProductionPlan.Phase.SUPPLY,
                spec.custody(ActorContainerItemOrder.StationPort.INPUT), Optional.of(spec.custody(ActorContainerItemOrder.StationPort.FUEL)),
                order.materials(), Optional.of(order), Map.of("minecraft:oak_log", heat), Optional.of("minecraft:oak_log"), heat, heat, Map.of());
        var plan = new SettlementProductionPlan(producer, 1, Set.of(), Set.of("minecraft:wheat", "minecraft:oak_log"), List.of(step),
                Map.of(), List.of(), new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan(Map.of()), Map.of(),
                List.of(new SettlementProductionPlan.Allocation(order.output(), true, Map.of(), Map.of(), 1, Map.of("minecraft:wheat", 3))));
        var capped = stock.apply(new ResourceAllocationChanged(stock.owner(), new OwnerOperationId(producer, OwnerOperationId.Kind.RESOURCE_ALLOCATE, 1), plan));
        var restored = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(capped));
        assertEquals(1, StationSupplyPlanning.suppliedBatch(RULES.workCatalog(), RULES.production(), station, restored, speed, 0).orElseThrow().batches(),
                "extra port stock and heat cannot enlarge the stock owner's admitted first operation after recovery");
        assertEquals(recipe.product().quantity(), StationSupplyPlanning.bind(RULES, station, restored, new SubjectId("work:bounded-first-batch")).outputQuantity());
        var selectedStation = station;
        assertThrows(IllegalArgumentException.class, () -> StationSupplyPlanning.bind(RULES.production(), selectedStation, restored,
                new SubjectId("work:oversized-first-batch"), new StationSupplyOrder.ReadyBatch(2, Map.of("minecraft:wheat", 6))));
        var unfuelled = ResourceStockState.fresh(stock.owner(), resources.destroy(fuel.id(), Map.of(COAL, 1), Map.of()), stock.controllers(), stock.sources());
        assertFalse(StationSupplyPlanning.ready(RULES, station, unfuelled, List.of(), 1000, 0), "no fuel cannot authorize a powered operation");
        var missingInput = ResourceStockState.fresh(stock.owner(), resources.destroy(input.id(), Map.of(WHEAT, 1), Map.of()), stock.controllers(), stock.sources());
        assertTrue(StationSupplyPlanning.ready(RULES, station, missingInput, List.of(), speed, 0), "losing one wheat must not block a batch still covered by grain and heat");
        assertEquals(20, order.readyBatch(recipe, missingInput, spec, HOME).orElseThrow().batches());
    }
    @Test void woodFuelBudgetAccountsForSpeedPaidWorkPortFuelAndForeignOrReservedStock() {
        var f = fixture(); var spec = f.station().station(); var work = RULES.workCatalog().replaceDefinition(new WorkCatalog.Definition(FoodCatalog.BREAD, WorkOperation.PRODUCE, HumanCapability.INDUSTRY, 640));
        var recipe = RULES.production().require(f.station().machine().operation().orElseThrow().recipeId());
        var depot = new SubjectId("container:wood"); var custody = new ResourceCustody.Container(depot); var account = ContainerResourceAccounts.id(custody);
        var storage = ContainerRecord.storage(depot, HOME, 27, StorageBlockKind.BARREL, new ResourceStoragePolicy(
                new ShipmentEndpoint.Storage(HOME, depot, spec.workerStation(), Optional.empty(), spec.workerStation()), ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE));
        var logs = new ResourceLot(COAL, HOME, "minecraft:oak_log", 6, "actual-timber", List.of());
        var ledger = new FungibleResourceLedger(Map.of(COAL, logs), Map.of(), Map.of(account, new CustodyAccount(account, custody, Map.of(COAL, 6), Map.of())), Map.of());
        assertEquals(3, ProductionFuelPolicy.nextDelivery(RULES.production(), work, recipe, ProductionStations.Machine.installed(spec.id()), spec,
                ledger, HOME, List.of(storage), 1000, 0).orElseThrow().quantity(), "one 300-tick log cannot cover 640 units of baking");
        assertEquals(5, ProductionFuelPolicy.nextDelivery(RULES.production(), work, recipe, ProductionStations.Machine.installed(spec.id()), spec,
                ledger, HOME, List.of(storage), 500, 0).orElseThrow().quantity(), "slower actual work needs more finite heat");
        var operation = f.station().machine().operation().orElseThrow();
        var partial = operation.withProgress(WorkProgress.pending(640, 0).resume(0, 1000, 200).pause(200));
        var machine = f.station().machine().replace(operation, partial);
        assertEquals(2, ProductionFuelPolicy.nextDelivery(RULES.production(), work, recipe, machine, spec, ledger, HOME, List.of(storage), 1000, 200).orElseThrow().quantity());
        var port = spec.custody(ActorContainerItemOrder.StationPort.FUEL); var portId = ContainerResourceAccounts.id(port);
        var delivered = ledger.transferToNewAccount(account, new CustodyAccount(portId, port, Map.of(COAL, 2), Map.of()));
        assertTrue(ProductionFuelPolicy.nextDelivery(RULES.production(), work, recipe, machine, spec, delivered, HOME, List.of(storage), 1000, 200).isEmpty());
        var buffered = ProductionFuelPolicy.nextDelivery(RULES.production(), work, recipe, machine, spec, delivered, HOME, List.of(storage), 1, 1000, 200, 640).orElseThrow();
        assertEquals(2, buffered.quantity(), "the remaining 440 heat and an ingredient-backed 640 next load need replenishment before the current load runs out");
        var allocation = new ClaimAllocation(new SubjectId("claim:foreign-work"), new SubjectId("resident:other"), HOME, "minecraft:oak_log", 6, Map.of(COAL, 6), ClaimPurpose.EXTERNAL_RESERVATION);
        var reserved = ledger.reserve(allocation, account);
        assertTrue(ProductionFuelPolicy.nextDelivery(RULES.production(), work, recipe, machine, spec, reserved, HOME, List.of(storage), 1000, 200).isEmpty());
        var foreign = new FungibleResourceLedger(Map.of(COAL, new ResourceLot(COAL, new SubjectId("settlement:other"), "minecraft:oak_log", 6, "foreign", List.of())),
                Map.of(), ledger.accounts(), Map.of());
        assertTrue(ProductionFuelPolicy.nextDelivery(RULES.production(), work, recipe, machine, spec, foreign, HOME, List.of(storage), 1000, 200).isEmpty());
    }
    @Test void replenishmentCannotMixFuelKindsOrPromiseMoreThanTheFuelSlotCanAccept() {
        var f = fixture(); var spec = f.station().station(); var recipe = RULES.production().require(BakeryRecipes.BREAD);
        var work = RULES.workCatalog().replaceDefinition(new WorkCatalog.Definition(FoodCatalog.BREAD, WorkOperation.PRODUCE, HumanCapability.INDUSTRY, 640));
        var depot = new SubjectId("container:mixed-fuel"); var custody = new ResourceCustody.Container(depot); var id = ContainerResourceAccounts.id(custody);
        var storage = ContainerRecord.storage(depot, HOME, 27, StorageBlockKind.BARREL, new ResourceStoragePolicy(
                new ShipmentEndpoint.Storage(HOME, depot, spec.workerStation(), Optional.empty(), spec.workerStation()), ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE));
        var held = new SubjectId("lot:port-planks"); var spare = new SubjectId("lot:spare-planks"); var log = new SubjectId("lot:birch");
        var port = spec.custody(ActorContainerItemOrder.StationPort.FUEL); var portId = ContainerResourceAccounts.id(port);
        var lots = Map.of(held, new ResourceLot(held, HOME, "minecraft:oak_planks", 2, "port", List.of()),
                spare, new ResourceLot(spare, HOME, "minecraft:oak_planks", 64, "warehouse", List.of()),
                log, new ResourceLot(log, HOME, "minecraft:birch_log", 1, "warehouse", List.of()));
        var ledger = new FungibleResourceLedger(lots, Map.of(), Map.of(portId, new CustodyAccount(portId, port, Map.of(held, 2), Map.of()),
                id, new CustodyAccount(id, custody, Map.of(spare, 64, log, 1), Map.of())), Map.of());
        var capacity = new ColdContainerCapacity(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, HOME),
                ResourceStockSource.fresh(f.stock().owner(), spec.containerId()), f.installed().container().compartmentLayout(), Set.of());
        assertEquals(0, capacity.remaining(ledger, port, "minecraft:birch_log"));
        assertEquals(62, capacity.remaining(ledger, port, "minecraft:oak_planks"));
        var delivery = ProductionFuelPolicy.nextDelivery(RULES.production(), work, recipe, ProductionStations.Machine.installed(spec.id()), spec,
                ledger, HOME, List.of(storage), 10, 0).orElseThrow();
        assertEquals("minecraft:oak_planks", delivery.item()); assertEquals(62, delivery.quantity());
        var incompatibleOnly = ledger.destroy(id, Map.of(spare, 64), Map.of());
        var prefetched = ProductionFuelPolicy.nextDelivery(RULES.production(), work, recipe, ProductionStations.Machine.installed(spec.id()), spec,
                incompatibleOnly, HOME, List.of(storage), 10, 0).orElseThrow();
        assertEquals("minecraft:birch_log", prefetched.item());
        assertEquals(0, capacity.remaining(incompatibleOnly, port, prefetched.item()), "preparation does not make an incompatible port writable");
        var full = ledger.transfer(id, portId, Map.of(spare, 62), Map.of());
        assertTrue(ProductionFuelPolicy.nextDelivery(RULES.production(), work, recipe, ProductionStations.Machine.installed(spec.id()), spec,
                full, HOME, List.of(storage), 1, 0).isEmpty());
        assertEquals(0, new ColdContainerCapacity(capacity.publisher(), capacity.source(), capacity.layout(), Set.of(spec.fuelSlot().orElseThrow()))
                .remaining(ledger, port, "minecraft:oak_planks"));
    }
    private record RepairFixture(Fixture world, ExactEquipmentState target, EquipmentMaintenance.Prepared prepared, ProductionOperation complete) { }
    private static RepairFixture repairFixture() {
        var base = productFixture("minecraft:stone_hoe", ProductionEquipment.FORGE); var old = base.station().station();
        var spec = new ProductionStationSpec(old.id(), old.facilityId(), old.containerId(), old.equipmentType(), old.capability(), old.workplaceId(),
                old.workerStation(), old.socketSurface(), old.facing(), old.inputSlots(), old.outputSlot(), old.fuelSlot(), OptionalInt.of(4));
        var registration = ((ProductionOutputAuthority.Independent) base.station().machine().outputAuthority()).world();
        var station = ProductionStationOwnerState.fresh(registration, HOME, spec); var grant = base.station().worker().orElseThrow();
        var recipe = RULES.production().recipes().stream().filter(value -> value.outcome() instanceof ProductionRecipeOutcome.Repair
                && value.product().itemKind().equals("minecraft:stone_hoe")).findFirst().orElseThrow();
        var input = base.stock().resources().accounts().get(ContainerResourceAccounts.id(spec.custody(ActorContainerItemOrder.StationPort.INPUT)));
        var material = input.lotQuantities().keySet().stream().filter(id -> base.stock().resources().lots().get(id).itemKind().equals("minecraft:cobblestone")).findFirst().orElseThrow();
        var before = new ExactItemStack(new SubjectId("item:damaged-hoe"), HOME, "minecraft:stone_hoe", 1,
                new InventoryCustody.ContainerSlot(spec.containerId(), 4), new ItemCondition(131, 130));
        var owner = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.EXACT_CUSTODY, before.id());
        var target = ExactEquipmentState.fresh(owner, before, Map.of(HOUSE, Set.of(ActorActivityKind.PRODUCTION)));
        var port = new ShipmentEndpoint.ProductionPort(HOME, spec, ActorContainerItemOrder.StationPort.MAINTENANCE_TARGET, spec.workerStation());
        var claim = new ExactEquipmentChange.Reserve(owner, new OwnerOperationId(HOUSE, OwnerOperationId.Kind.EQUIPMENT_RESERVE, 1), 0, before, grant.request(), port);
        target = target.apply(claim);
        var operation = new ProductionOperation(new ProductionOperation.Id(new SubjectId("production:repair")), spec.id(), grant.execution().activityOwnerId(), recipe.id(),
                new ProductionOperation.RepairInput(new ProductionOperation.FungibleInput(input.id(), Map.of(material, 1), Map.of()), before), before.id(), 1, 1,
                Optional.empty(), false, new ProductionOperation.SettlementInitiator(HOME), Optional.empty());
        station = station.started(operation, grant, 0).apply(station);
        long work = RULES.workCatalog().require(before.itemKind(), WorkOperation.PRODUCE).workUnits();
        var complete = operation.withProgress(WorkProgress.pending(work, 0).resume(0, 1000, work).pause(work));
        station = new ProductionStationOwnerState.Changed(station.revision(), station.machine().replace(operation, complete), station.worker(), Optional.empty(), work).apply(station);
        var after = ProductionIndividualResult.resolve(recipe, RULES.tools(), before.id(), HOME, new InventoryCustody.ContainerSlot(spec.containerId(), spec.outputSlot()), Optional.of(before));
        var prepared = new EquipmentMaintenance.Prepared(owner, new OwnerOperationId(HOUSE, OwnerOperationId.Kind.EQUIPMENT_MAINTENANCE_PREPARE, 2), target.revision(), claim, spec, complete, after);
        var installed = new ResourceStockGenesis.Source(new ContainerRecord(spec.containerId(), HOME, spec.inventorySize(), ContainerPurpose.PRODUCTION_STATION, Optional.of(spec)),
                base.installed().surface(), base.installed().custody());
        return new RepairFixture(new Fixture(station, installed, base.stock(), base.attendance()), target, prepared, complete);
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    void lostRepairMaterialClosesItsFenceReservationAndWorkerWithoutMovingOrRepairingTheTool(boolean fenced) {
        var f = repairFixture(); var w = f.world(); var spec = w.station().station();
        long tick = f.complete().progress().orElseThrow().evaluatedAtTick();
        var target = fenced ? f.target().apply(f.prepared()) : f.target();
        var withdrawal = ResourceStockOperatorWithdrawal.prepare(w.stock(), spec.containerId(), "minecraft:cobblestone",
                w.stock().resources().totalQuantity(HOME, "minecraft:cobblestone")).orElseThrow();
        var stock = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(w.stock().apply(
                ResourceStockCodec.event(ResourceStockCodec.event(withdrawal)))));
        var station = ProductionStationReview.review(w.station(), stock, Optional.of(w.attendance()), w.installed(),
                RULES.production(), RULES.workCatalog(), RULES.tools(), tick, Optional.of(target)).orElseThrow().apply(w.station());
        assertTrue(station.machine().operation().isEmpty()); assertTrue(station.pending().isEmpty());
        var port = new ShipmentEndpoint.ProductionPort(HOME, spec, ActorContainerItemOrder.StationPort.MAINTENANCE_TARGET, spec.workerStation());
        var maintenance = new HouseholdProductionJob.Maintenance(new HouseholdProductionJob.EquipmentDelivery(
                target.owner(), port, port, Optional.of(f.prepared().claim()), Optional.empty()), true);
        var job = new HouseholdProductionJob(w.station().worker().orElseThrow().request(), spec, f.complete(), List.of(),
                new HouseholdProductionJob.StationOutput(f.complete().outputId()), SettlementActivityState.Stage.ACTIVE, 0,
                HouseholdProductionJob.Phase.WORK, spec.workerStation(), Optional.empty(), tick, 1, Optional.empty(), Optional.of(maintenance));
        java.util.function.BiFunction<SettlementActivityState, ExactEquipmentState, SettlementActivityState> advance = (home, item) ->
                productionStep(w, home, station, stock, w.attendance().body(), false, tick + 1, List.of(), Optional.of(item))
                        .orElseThrow().apply(home);
        var home = productionHome(job);
        if (fenced) {
            home = advance.apply(home, target);
            var cancelled = assertInstanceOf(EquipmentMaintenance.Cancelled.class,
                    home.people().get(ACTOR).production().orElseThrow().maintenance().orElseThrow().transport().request().orElseThrow());
            target = ExactEquipmentCodec.snapshot(ExactEquipmentCodec.snapshot(target.apply(
                    ExactEquipmentCodec.event(ExactEquipmentCodec.event(cancelled)))));
            home = advance.apply(home, target);
        }
        home = advance.apply(home, target);
        var release = assertInstanceOf(ExactEquipmentChange.Release.class,
                home.people().get(ACTOR).production().orElseThrow().maintenance().orElseThrow().transport().request().orElseThrow());
        assertEquals(f.prepared().claim().operation(), release.reservation());
        target = ExactEquipmentCodec.snapshot(ExactEquipmentCodec.snapshot(target.apply(
                ExactEquipmentCodec.event(ExactEquipmentCodec.event(release)))));
        home = advance.apply(home, target);
        var releasing = home.people().get(ACTOR).production().orElseThrow();
        assertEquals(SettlementActivityState.Stage.RELEASING, releasing.stage());
        assertEquals(f.target().item(), target.item(), "cancellation changes neither tool custody nor condition");
        assertTrue(target.reservation().isEmpty()); assertTrue(target.maintenance().isEmpty()); assertFalse(target.nativePending());
        var authorityRelease = releasing.release().orElseThrow();
        var authority = w.attendance().authority().opened(authorityRelease)
                .checkpointed(new ResidentAuthorityChange.Checkpoint(authorityRelease, ResidentAuthorityChange.Party.ACTIVITY, HOUSE))
                .checkpointed(new ResidentAuthorityChange.Checkpoint(authorityRelease, ResidentAuthorityChange.Party.PHYSICAL, w.attendance().body().body().owner())).completed();
        var released = new Fixture(w.station(), w.installed(), stock,
                new ProductionStationReview.Attendance(authority, w.attendance().body(), true, w.attendance().speedPermille()));
        home = productionStep(released, home, station, stock, released.attendance().body(), false, tick + 2,
                List.of(), Optional.of(target)).orElseThrow().apply(home);
        assertTrue(home.people().get(ACTOR).production().isEmpty()); assertTrue(authority.current().isEmpty());
        assertEquals(0, stock.resources().totalQuantity(HOME, "minecraft:cobblestone"));
        assertFalse(station.machine().outputAdmission().isPresent());
    }

    // The owner may have received both target and material before assigning
    // the operator. A retained SUPPLY then precedes both reservation and Start.
    private static final ResidentWorkPermissions REPAIR_PERMISSION = new ResidentWorkPermissions(Map.of(ResidentWorkKind.PRODUCTION, Set.of(ACTOR)));
    private record DeliveredRepair(Fixture world, ExactEquipmentState item, SettlementActivityState home) {
        SettlementActivityState advance(SettlementActivityState current, ExactEquipmentState actual, long tick) {
            return productionStep(world, current, world.station(), world.stock(), world.attendance().body(), false,
                    tick, List.of(), Optional.of(actual)).orElseThrow().apply(current);
        }
    }
    private static HouseholdProductionJob repairJob(SettlementActivityState state) {
        return state.people().get(ACTOR).production().orElseThrow();
    }
    private static ExactEquipmentChange equipmentRequest(SettlementActivityState state) {
        return repairJob(state).equipmentTransport().request().orElseThrow();
    }
    private static DeliveredRepair deliveredRepair() {
        var f = repairFixture(); var base = f.world(); var spec = base.station().station();
        var registration = ((ProductionOutputAuthority.Independent) base.station().machine().outputAuthority()).world();
        var station = ProductionStationOwnerState.fresh(registration, HOME, spec);
        var item = ExactEquipmentState.fresh(f.target().owner(), f.target().item(), f.target().permittedUses());
        var order = new StationSupplyOrder(station.owner(), 1, f.complete().recipeId(), 1, Map.of("minecraft:cobblestone", 1),
                Optional.of(item.item()), item.item().id());
        station = station.prepared(order).apply(station);
        var step = new SettlementProductionPlan.Step(order.output(), station.owner(), order.recipe(), SettlementProductionPlan.Phase.SUPPLY,
                spec.custody(ActorContainerItemOrder.StationPort.INPUT), Optional.empty(), order.materials(), Optional.of(order),
                Map.of(), Optional.empty(), 0, 0, Map.of());
        var owner = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME);
        var plan = new SettlementProductionPlan(owner, 1, Set.of(), Set.of("minecraft:cobblestone"), List.of(step), Map.of(), List.of(),
                new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan(Map.of()), Map.of(),
                List.of(new SettlementProductionPlan.Allocation(order.output(), true, Map.of(), Map.of())));
        var stock = base.stock().apply(new ResourceAllocationChanged(base.stock().owner(),
                new OwnerOperationId(owner, OwnerOperationId.Kind.RESOURCE_ALLOCATE, 1), plan));
        var port = new ShipmentEndpoint.ProductionPort(HOME, spec, ActorContainerItemOrder.StationPort.MAINTENANCE_TARGET, spec.workerStation());
        var maintenance = new HouseholdProductionJob.Maintenance(new HouseholdProductionJob.EquipmentDelivery(
                item.owner(), port, port, Optional.empty(), Optional.empty()), true);
        var done = f.complete();
        var initial = new ProductionOperation(done.id(), spec.id(), done.orderId(), order.recipe(), done.inputCustody(), order.output(),
                1, 1, Optional.empty(), false, done.initiator(), Optional.empty(), Optional.of(order.intent()));
        var job = new HouseholdProductionJob(base.station().worker().orElseThrow().request(), spec, initial, List.of(),
                new HouseholdProductionJob.StationOutput(order.output()), SettlementActivityState.Stage.ACTIVE, 0,
                HouseholdProductionJob.Phase.WORK, spec.workerStation(), Optional.empty(), 0, 1, Optional.empty(), Optional.of(maintenance));
        return new DeliveredRepair(new Fixture(station, base.installed(), stock, base.attendance()), item, productionHome(job));
    }
    @Test void admissionEvidenceReportsTheDecidingInputWithoutChangingTheOrder() {
        var f = deliveredRepair(); var w = f.world();
        var recipe = RULES.production().require(repairJob(f.home()).operation().recipeId());
        var evidence = new ArrayList<StationDecision>();
        int plain = OwnedProductionDemand.executableBatches(RULES, w.stock(), List.of(), w.station(), recipe, 2, 1000, 0);
        int observed = OwnedProductionDemand.executableBatches(RULES, w.stock(), List.of(), w.station(), recipe, 2, 1000, 0, 0, evidence::add);
        assertEquals(plain, observed);
        assertEquals(1, evidence.size());
        assertEquals(1, evidence.getFirst().facts().get("limit"));
        assertEquals(plain, evidence.getFirst().facts().get("accepted"));
        assertEquals(w.station().station().id().value(), evidence.getFirst().station());
    }

    @Test void deliveredRepairReservesBeforeTheMachineStarts() {
        var f = deliveredRepair(); var w = f.world();
        assertTrue(w.station().machine().operation().isEmpty() && w.station().pending().isEmpty());
        assertTrue(StationSupplyPlanning.maintenanceBacked(w.stock(), f.item()));
        var requesting = f.advance(f.home(), f.item(), 1);
        var job = requesting.people().get(ACTOR).production().orElseThrow();
        assertEquals(SettlementActivityState.Stage.ACTIVE, job.stage());
        var reserve = assertInstanceOf(ExactEquipmentChange.Reserve.class, job.equipmentTransport().request().orElseThrow());
        assertFalse(ProductionMaintenanceReview.canStart(job, w.station(), w.stock(), REPAIR_PERMISSION));
        requesting = SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(requesting));
        assertTrue(productionStep(w, requesting, w.station(), w.stock(), w.attendance().body(), false,
                2, List.of(), Optional.of(f.item())).isEmpty(), "keep the same reservation during a delayed answer");
        var claimed = ExactEquipmentCodec.snapshot(ExactEquipmentCodec.snapshot(f.item().apply(reserve)));
        assertEquals(claimed, claimed.apply(reserve));
        var confirmed = f.advance(requesting, claimed, 3);
        var current = repairJob(confirmed);
        assertEquals(claimed.reservation(), current.equipmentTransport().reservation());
        assertTrue(current.equipmentTransport().request().isEmpty());
        assertFalse(ProductionMaintenanceReview.canStart(current, w.station(), w.stock(), ResidentWorkPermissions.none()));
        assertTrue(ProductionMaintenanceReview.canStart(current, w.station(), w.stock(), REPAIR_PERMISSION));
        assertTrue(productionStep(w, confirmed, w.station(), w.stock(), w.attendance().body(), false,
                4, List.of(), Optional.of(claimed)).isEmpty(), "hold the reservation while awaiting Start");

        var station = w.station().started(current.operation(), w.attendance().authority().current().orElseThrow(), 4).apply(w.station());
        long tick = 5;
        while (!station.machine().operation().orElseThrow().complete() && tick < 10000) {
            var change = ProductionStationReview.review(station, w.stock(), Optional.of(w.attendance()), w.installed(),
                    RULES.production(), RULES.workCatalog(), RULES.tools(), tick, Optional.of(claimed));
            if (change.isPresent()) station = change.orElseThrow().apply(station);
            tick += 20;
        }
        var completed = station.machine().operation().orElseThrow();
        assertTrue(completed.complete());
        assertTrue(station.pending().isEmpty());
        var after = ProductionIndividualResult.resolve(RULES.production().require(completed.recipeId()), RULES.tools(),
                claimed.item().id(), HOME, new InventoryCustody.ContainerSlot(current.station().containerId(), current.station().outputSlot()),
                claimed.currentItem());
        var action = new EquipmentMaintenance.Prepared(claimed.owner(),
                new OwnerOperationId(HOUSE, OwnerOperationId.Kind.EQUIPMENT_MAINTENANCE_PREPARE, 2), claimed.revision(),
                reserve, current.station(), completed, after);
        var preparing = productionStep(w, confirmed, station, w.stock(), w.attendance().body(), false, tick, List.of(),
                Optional.of(claimed), Optional.of(action), Optional.empty()).orElseThrow().apply(confirmed);
        var fenced = claimed.apply(equipmentRequest(preparing));
        var armed = productionStep(w, preparing, station, w.stock(), w.attendance().body(), false, ++tick, List.of(),
                Optional.of(fenced)).orElseThrow().apply(preparing);
        station = ProductionStationReview.review(station, w.stock(), Optional.of(w.attendance()), w.installed(),
                RULES.production(), RULES.workCatalog(), RULES.tools(), ++tick, Optional.of(fenced)).orElseThrow().apply(station);
        var use = station.pending().orElseThrow().cold().orElseThrow();
        var stock = w.stock().apply(use);
        assertEquals(stock, stock.apply(use));
        station = ProductionStationReview.review(station, stock, Optional.of(w.attendance()), w.installed(),
                RULES.production(), RULES.workCatalog(), RULES.tools(), ++tick, Optional.of(fenced)).orElseThrow().apply(station);
        var finished = new DeliveredRepair(new Fixture(station, w.installed(), stock, w.attendance()), fenced, armed);
        var applying = finished.advance(armed, fenced, ++tick);
        var repaired = fenced.apply(equipmentRequest(applying));
        var settled = finished.advance(applying, repaired, ++tick);
        var releasing = finished.advance(settled, repaired, ++tick);
        var free = repaired.apply(equipmentRequest(releasing));
        var released = finished.advance(releasing, free, ++tick);
        assertTrue(repairJob(released).maintenance().isEmpty());
        assertTrue(free.reservation().isEmpty());
        assertEquals(f.item().item().id(), free.item().id());
        assertEquals(after, free.item());
        assertEquals(w.stock().resources().totalQuantity(HOME, "minecraft:cobblestone") - 1,
                stock.resources().totalQuantity(HOME, "minecraft:cobblestone"));
    }

    @Test void deliveredRepairCancelsOnlyItsOwnLoanAcrossDelayedConfirmationAndFailedStart() {
        var f = deliveredRepair(); var w = f.world();
        var station = new ProductionStationOwnerState.Changed(w.station().revision(), w.station().machine(), Optional.empty(),
                Optional.empty(), 0, Optional.empty()).apply(w.station());
        var revoked = new DeliveredRepair(new Fixture(station, w.installed(), w.stock(), w.attendance()), f.item(), f.home());
        assertEquals(SettlementActivityState.Stage.RELEASING, repairJob(revoked.advance(f.home(), f.item(), 1)).stage());
        var requesting = f.advance(f.home(), f.item(), 1);
        var claim = assertInstanceOf(ExactEquipmentChange.Reserve.class, equipmentRequest(requesting));
        var claimed = f.item().apply(claim);
        var confirmed = f.advance(requesting, claimed, 2);
        var rejectedStart = productionHome(repairJob(confirmed).clearing(3));
        for (var current : List.of(requesting, confirmed, rejectedStart)) {
            var path = current == rejectedStart ? f : revoked;
            var releasing = path.advance(current, claimed, 4);
            var release = assertInstanceOf(ExactEquipmentChange.Release.class, equipmentRequest(releasing));
            assertEquals(claim.operation(), release.reservation());
            var free = claimed.apply(release);
            assertEquals(f.item().item(), free.item());
            assertTrue(free.reservation().isEmpty());
            var ended = path.advance(releasing, free, 5);
            assertEquals(SettlementActivityState.Stage.RELEASING, repairJob(ended).stage());
        }
        var denied = productionStep(w, requesting, w.station(), w.stock(), w.attendance().body(), false, 7,
                List.of(), Optional.of(f.item()), Optional.empty(), Optional.of(claim)).orElseThrow().apply(requesting);
        assertEquals(SettlementActivityState.Stage.RELEASING, repairJob(denied).stage());
        assertTrue(repairJob(denied).equipmentTransport().reservation().isEmpty());
    }

    @Test void deliveredRepairFollowsTheRetainedOrderRatherThanThePlanNumberOrSimilarMaterials() {
        var f = deliveredRepair(); var w = f.world(); var old = w.stock().allocations().plan().orElseThrow();
        var operation = repairJob(f.home()).operation();
        for (boolean retain : List.of(true, false)) {
            var plan = new SettlementProductionPlan(old.owner(), 2, old.stores(), old.managedItems(),
                    retain ? old.steps() : List.of(), Map.of(), old.chain(), old.supply(), old.targets(), retain ? old.allocations() : List.of());
            var stock = w.stock().apply(new ResourceAllocationChanged(w.stock().owner(),
                    new OwnerOperationId(old.owner(), OwnerOperationId.Kind.RESOURCE_ALLOCATE, 2), plan));
            assertEquals(retain, ProductionMaintenanceReview.prepared(w.station(), stock, operation));
        }
        var spec = w.station().station();
        var loss = ResourceStockOperatorWithdrawal.prepare(w.stock(), spec.containerId(), "minecraft:cobblestone",
                w.stock().resources().totalQuantity(HOME, "minecraft:cobblestone")).orElseThrow();
        assertFalse(ProductionMaintenanceReview.prepared(w.station(), w.stock().apply(loss), operation));
        var target = f.item().item();
        var changed = new ExactItemStack(target.id(), HOME, target.itemKind(), target.count(), target.custody(), new ItemCondition(131, 125));
        var substitute = ExactEquipmentState.fresh(f.item().owner(), changed, f.item().permittedUses());
        assertEquals(SettlementActivityState.Stage.RELEASING, repairJob(f.advance(f.home(), substitute, 1)).stage());
    }

    @Test void deliveredRepairNeverReleasesACompetingLoanOrReissuesASettledReservation() {
        var f = deliveredRepair(); var w = f.world(); var requesting = f.advance(f.home(), f.item(), 1);
        var claim = assertInstanceOf(ExactEquipmentChange.Reserve.class, equipmentRequest(requesting));
        var rival = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.ACTOR_EXECUTION, new SubjectId("resident:other"));
        var acquire = new ResidentAuthorityChange.Acquire(rival, new OwnerOperationId(HOUSE, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 2),
                0, Optional.empty(), new ResidentAuthorityChange.Activity(ActorActivityKind.PRODUCTION, new SubjectId("work:rival"),
                ActorActivityCapability.Interruption.RETAIN_CONTINUATION), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var other = new ExactEquipmentChange.Reserve(claim.target(), claim.operation(), claim.expectedRevision(),
                claim.expectedItem(), acquire, claim.source());
        var competing = f.item().apply(other);
        var held = f.item().apply(claim); var settled = f.advance(requesting, held, 2);
        for (var state : List.of(f.home(), requesting, settled)) {
            var next = repairJob(f.advance(state, competing, 3));
            assertEquals(SettlementActivityState.Stage.RELEASING, next.stage());
            assertTrue(next.equipmentTransport().request().isEmpty());
            assertFalse(ProductionMaintenanceReview.canStart(next, w.station(), w.stock(), REPAIR_PERMISSION));
        }
        var delayed = productionStep(w, requesting, w.station(), w.stock(), w.attendance().body(), false,
                4, List.of(), Optional.of(held), Optional.empty(), Optional.of(claim)).orElseThrow().apply(requesting);
        assertEquals(held.reservation(), repairJob(delayed).equipmentTransport().reservation());
        assertTrue(ProductionMaintenanceReview.canStart(repairJob(delayed), w.station(), w.stock(), REPAIR_PERMISSION));
    }

    private record RepairReceipt(ExactEquipmentState tool, ProductionStationOwnerState station, ResourceStockState stock) { }

    private static RepairReceipt finishRepair(RepairFixture f, FrontierRuleset rules, CanonicalOwnerId house) {
        var w = f.world();
        long tick = f.complete().progress().orElseThrow().evaluatedAtTick();
        var targetWait = ProductionStationReview.decide(w.station(), w.stock(), Optional.of(w.attendance()), w.installed(), rules.production(), rules.workCatalog(), rules.tools(), tick, Optional.of(f.target()));
        assertEquals(Set.of(ProductionStationReview.Reason.REPAIR_TARGET), targetWait.gate().reasons());
        assertTrue(targetWait.gate().deadline().isEmpty());
        var waiting = targetWait.change().orElseThrow();
        assertTrue(waiting.pending().isEmpty(), "paid work alone cannot change an unfenced exact target");
        var target = ExactEquipmentCodec.snapshot(ExactEquipmentCodec.snapshot(f.target().apply(f.prepared())));
        assertTrue(target.nativePending());
        assertThrows(IllegalArgumentException.class, () -> target.apply(new ExactEquipmentChange.Release(target.owner(),
                new OwnerOperationId(house, OwnerOperationId.Kind.EQUIPMENT_RELEASE, 3), f.prepared().claim().operation())));
        var effect = ProductionStationReview.review(w.station(), w.stock(), Optional.of(w.attendance()), w.installed(), rules.production(), rules.workCatalog(), rules.tools(), tick, Optional.of(target)).orElseThrow();
        var station = effect.apply(w.station()); var use = (StationStockUse.Repair) station.pending().orElseThrow().use();
        use.validate(rules.production(), rules.workCatalog(), w.stock().resources());
        var stock = w.stock().apply(station.pending().orElseThrow().cold().orElseThrow());
        station = ProductionStationOwnerCodec.snapshot(ProductionStationOwnerCodec.snapshot(station));
        station = ProductionStationReview.review(station, stock, Optional.of(w.attendance()), w.installed(), rules.production(), rules.workCatalog(), rules.tools(), tick + 1, Optional.of(target)).orElseThrow().apply(station);
        var terminalCoverage = ProductionEquipmentCoverage.read(RULES, HOME, List.of(target), List.of(station), stock, List.of());
        assertTrue(terminalCoverage.physical().isEmpty(), "fenced preimage is not productive equipment");
        assertEquals(f.prepared().after().condition(), terminalCoverage.projected().getFirst().condition(),
                "transformed repair uses its exact retained after-image without more manufacture");
        var applied = new EquipmentMaintenance.Applied(f.prepared(), new OwnerOperationId(house, OwnerOperationId.Kind.EQUIPMENT_MAINTENANCE_APPLIED, 3), station.machine().operation().orElseThrow());
        var repaired = ExactEquipmentCodec.snapshot(ExactEquipmentCodec.snapshot(target.apply(ExactEquipmentCodec.event(ExactEquipmentCodec.event(applied)))));
        assertEquals(f.prepared().after(), repaired.item()); assertFalse(repaired.nativePending());
        assertEquals(repaired, repaired.apply(applied), "repeated completion cannot restore condition twice");
        return new RepairReceipt(repaired, station, stock);
    }

    static ExactEquipmentState verifyMinedRepair(ProductionStationOwnerState station, ExactItemStack quoted, ResourceStockState stock,
            ResourceLot lot, StationSupplyOrder order, FrontierRuleset rules, CanonicalOwnerId house, SubjectId worker) {
        var world = house.world();
        var settlement = house.subject();
        var spec = station.station();
        assertEquals(station.owner(), order.producer());
        var workerOwner = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.ACTOR_EXECUTION, worker);
        var activity = new ResidentAuthorityChange.Acquire(workerOwner, new OwnerOperationId(house, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1),
                0, Optional.empty(), new ResidentAuthorityChange.Activity(ActorActivityKind.PRODUCTION, order.output(),
                ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.PRODUCTION).interruption()),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var authority = ResidentAuthorityState.vacant(workerOwner, Map.of(house, Set.of(ActorActivityKind.PRODUCTION))).opened(activity).completed();
        var physical = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, worker);
        var body = new ActorBodyOwnerState(new ActorBodyState(physical, ActorLocation.standingOn(spec.workerStation(), ActorKind.RESIDENT,
                UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
        var attendance = new ProductionStationReview.Attendance(authority, body, true, 1000);
        var grant = authority.current().orElseThrow();
        var recipe = rules.production().recipes().stream().filter(value -> value.id().equals(order.recipe())).findFirst().orElseThrow();
        var before = quoted.withCustody(new InventoryCustody.ContainerSlot(spec.containerId(),
                spec.slot(ActorContainerItemOrder.StationPort.MAINTENANCE_TARGET)));
        assertTrue(order.matchesMaintenance(before));
        var owner = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.EXACT_CUSTODY, before.id());
        var fields = new CanonicalOwnerId(world, CanonicalOwnerId.Kind.CULTIVATION, settlement);
        var target = ExactEquipmentState.fresh(owner, before, Map.of(house, Set.of(ActorActivityKind.PRODUCTION),
                fields, Set.of(ActorActivityKind.FIELD_HARVEST)));
        var port = new ShipmentEndpoint.ProductionPort(settlement, spec, ActorContainerItemOrder.StationPort.MAINTENANCE_TARGET, spec.workerStation());
        var claim = new ExactEquipmentChange.Reserve(owner, new OwnerOperationId(house, OwnerOperationId.Kind.EQUIPMENT_RESERVE, 1), 0, before, grant.request(), port);
        target = target.apply(claim);
        var input = ContainerResourceAccounts.id(spec.custody(ActorContainerItemOrder.StationPort.INPUT));
        var operation = new ProductionOperation(new ProductionOperation.Id(new SubjectId("production:recovery")), spec.id(),
                grant.execution().activityOwnerId(), recipe.id(), new ProductionOperation.RepairInput(
                        new ProductionOperation.FungibleInput(input, Map.of(lot.id(), 1), Map.of()), before), before.id(), 1, 1,
                Optional.empty(), false, new ProductionOperation.SettlementInitiator(settlement), Optional.empty());
        station = station.started(operation, grant, 0).apply(station);
        long work = rules.workCatalog().require(before.itemKind(), WorkOperation.PRODUCE).workUnits();
        var complete = operation.withProgress(WorkProgress.pending(work, 0).resume(0, 1000, work).pause(work));
        station = new ProductionStationOwnerState.Changed(station.revision(), station.machine().replace(operation, complete), station.worker(), Optional.empty(), work).apply(station);
        var after = ProductionIndividualResult.resolve(recipe, rules.tools(), before.id(), settlement,
                new InventoryCustody.ContainerSlot(spec.containerId(), spec.outputSlot()), Optional.of(before));
        var prepared = new EquipmentMaintenance.Prepared(owner, new OwnerOperationId(house, OwnerOperationId.Kind.EQUIPMENT_MAINTENANCE_PREPARE, 2),
                target.revision(), claim, spec, complete, after);
        var installed = new ResourceStockGenesis.Source(new ContainerRecord(spec.containerId(), settlement, spec.inventorySize(),
                ContainerPurpose.PRODUCTION_STATION, Optional.of(spec)),
                new ContainerSurface(spec.containerId(), spec.socketSurface().support().offset(0, 1, 0), ContainerSurfaceStatus.ACTIVE),
                new PhysicalCustodyLease(ReferenceContainerCustody.scopeId(spec.containerId()), spec.containerId(),
                        ReferenceContainerCustody.PROVIDER_ID, 1, 0, 0, PhysicalCustodyLeaseStatus.ACQUIRED, null));
        var fixed = finishRepair(new RepairFixture(new Fixture(station, installed, stock, attendance), target, prepared, complete), rules, house);
        assertFalse(fixed.stock().resources().lots().containsKey(lot.id()));
        assertEquals(quoted.id(), fixed.tool().item().id());
        assertTrue(fixed.tool().item().condition().damage() < quoted.condition().damage());
        return fixed.tool().apply(new ExactEquipmentChange.Release(owner, new OwnerOperationId(house,
                OwnerOperationId.Kind.EQUIPMENT_RELEASE, 4), claim.operation()));
    }

    @Test void repairCannotDebitMaterialsBeforeExactFenceAndPreservesOneIdentityAcrossRecovery() {
        var f = repairFixture(); var w = f.world(); long tick = f.complete().progress().orElseThrow().evaluatedAtTick();
        var machinePort = new ShipmentEndpoint.ProductionPort(HOME, w.station().station(), ActorContainerItemOrder.StationPort.MAINTENANCE_TARGET, w.station().station().workerStation());
        assertThrows(IllegalArgumentException.class, machinePort::receivingPort);
        assertThrows(IllegalArgumentException.class, () -> new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(w.station().station(), ActorContainerItemOrder.StationPort.MAINTENANCE_TARGET));
        var depot = new ShipmentEndpoint.Storage(HOME, new SubjectId("container:repair-depot"), w.station().station().workerStation(), Optional.empty(), w.station().station().workerStation());
        var delivery = new HouseholdProductionJob.EquipmentDelivery(f.target().owner(), new ShipmentEndpoint.ProductionPort(HOME, w.station().station(),
                ActorContainerItemOrder.StationPort.OUTPUT, w.station().station().workerStation()), depot, Optional.empty(), Optional.empty());
        var maintenance = new HouseholdProductionJob.Maintenance(new HouseholdProductionJob.EquipmentDelivery(f.target().owner(), machinePort, machinePort,
                Optional.of(f.prepared().claim()), Optional.of(f.prepared())), true);
        var job = new HouseholdProductionJob(w.station().worker().orElseThrow().request(), w.station().station(), f.complete(), List.of(), delivery,
                SettlementActivityState.Stage.ACTIVE, 0, HouseholdProductionJob.Phase.WORK, depot.station(), Optional.empty(), tick, 1, Optional.empty(), Optional.of(maintenance));
        var household = SettlementActivityState.fresh(HOUSE, List.of(ACTOR), RULES.residentLife());
        household = new SettlementActivityState(HOUSE, 1, Map.of(ACTOR, household.people().get(ACTOR).withProduction(Optional.of(job))), Optional.empty());
        assertEquals(job, SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(household)).people().get(ACTOR).production().orElseThrow());

        var result = finishRepair(f, RULES, HOUSE);
        var repaired = result.tool(); var station = result.station(); var stock = result.stock();
        var used = new ExactItemStack(repaired.item().id(), HOME, repaired.item().itemKind(), 1, repaired.item().custody(), repaired.item().condition().wear(1));
        var usedState = ExactEquipmentState.fresh(repaired.owner(), used, repaired.permittedUses());
        var actualCoverage = ProductionEquipmentCoverage.read(RULES, HOME, List.of(usedState), List.of(station), stock, List.of());
        assertEquals(1, actualCoverage.projected().size());
        assertEquals(used.condition(), actualCoverage.projected().getFirst().condition(), "retained transformed operation cannot restore spent wear again");
        assertEquals(used.condition(), ProductionEquipmentCoverage.read(RULES, HOME, List.of(usedState), List.of(w.station()), stock, List.of()).physical().getFirst().condition(),
                "an older station publication cannot hide the exact owner's newer usable result");
        assertEquals(w.stock().resources().totalQuantity(HOME, "minecraft:cobblestone") - 1, stock.resources().totalQuantity(HOME, "minecraft:cobblestone"));
        assertEquals(0, stock.resources().totalQuantity(HOME, "minecraft:stone_hoe"), "repair does not mint a fungible tool or a second owner");
    }
    @Test void rejectedRepairTargetLoanCannotSkipOutstandingMaterialTrips() {
        var f = repairFixture(); var w = f.world(); var spec = w.station().station(); var grant = w.station().worker().orElseThrow();
        var source = new ShipmentEndpoint.Storage(HOME, new SubjectId("container:repair-source"), spec.workerStation(), Optional.empty(), spec.workerStation());
        var input = f.complete().inputCustody().materials().orElseThrow(); var pocket = new SubjectId("custody:repair-material");
        var lots = input.lots(); var material = w.stock().resources().lots().get(lots.keySet().iterator().next()).itemKind();
        var take = new ActorContainerItemOrder(grant.execution().activityOwnerId(), ACTOR, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(ContainerResourceAccounts.id(new ResourceCustody.Container(source.containerId())), new ResourceCustody.Container(source.containerId()),
                    pocket, new ResourceCustody.Actor(ACTOR), Optional.empty(), material, lots),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(source.containerId()), source.station(), new ActorItemSlot.Pocket(0), 2, 1);
        var place = new ActorContainerItemOrder(take.ownerId(), ACTOR, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(pocket, new ResourceCustody.Actor(ACTOR), input.accountId(), spec.custody(ActorContainerItemOrder.StationPort.INPUT), Optional.empty(), material, lots),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(spec, ActorContainerItemOrder.StationPort.INPUT), spec.workerStation(), new ActorItemSlot.Pocket(0), 4, 1);
        var request = new ExactEquipmentChange.Reserve(f.target().owner(), new OwnerOperationId(HOUSE, OwnerOperationId.Kind.EQUIPMENT_RESERVE, 2), f.target().revision(),
                f.target().item(), grant.request(), source);
        var port = new ShipmentEndpoint.ProductionPort(HOME, spec, ActorContainerItemOrder.StationPort.MAINTENANCE_TARGET, spec.workerStation());
        var output = new HouseholdProductionJob.EquipmentDelivery(f.target().owner(), new ShipmentEndpoint.ProductionPort(HOME, spec, ActorContainerItemOrder.StationPort.OUTPUT, spec.workerStation()),
                source, Optional.empty(), Optional.empty());
        var job = new HouseholdProductionJob(grant.request(), spec, f.complete(), List.of(new HouseholdProductionJob.Trip(take, place)), output,
                SettlementActivityState.Stage.ACTIVE, 0, HouseholdProductionJob.Phase.TO_SOURCE, source.station(), Optional.empty(), 0, 1, Optional.empty(),
                Optional.of(new HouseholdProductionJob.Maintenance(new HouseholdProductionJob.EquipmentDelivery(f.target().owner(), source, port, Optional.of(request), Optional.of(request)), false)));
        var person = new SettlementActivityState.Person(ResidentNutrition.nourishedAtTick(0, RULES.residentLife()), ResidentStarvation.NONE, Optional.empty(), 0, Optional.of(job));
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME),
                new ResidentWorkPermissions(Map.of(ResidentWorkKind.PRODUCTION, Set.of(ACTOR))));
        var inputFacts = new SettlementProductionReview.Input(person, w.attendance().authority(), w.attendance().body(), w.stock(), economy, Optional.of(w.station()),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, 1, Optional.empty(), Optional.of(f.target()),
                Optional.empty(), Optional.of(request));
        var next = ProductionEquipmentReview.advance(job, inputFacts, false).orElseThrow();
        assertEquals(HouseholdProductionJob.Phase.TO_SOURCE, next.phase()); assertEquals(0, next.trip());
        assertTrue(next.maintenance().orElseThrow().transport().request().isEmpty());
        assertFalse(next.maintenance().orElseThrow().delivered()); assertEquals(job.materials(), next.materials());
    }
    @Test void closedUnusedRepairUnblocksExactOwnerWithoutRestorationAndDoesNotTreatTimeoutAsCancellation() {
        var f = repairFixture(); var target = f.target().apply(f.prepared()); var w = f.world();
        assertThrows(IllegalArgumentException.class, () -> new EquipmentMaintenance.Cancelled(f.prepared(),
                new OwnerOperationId(HOUSE, OwnerOperationId.Kind.EQUIPMENT_MAINTENANCE_CANCELLED, 3), w.station(), Optional.empty()));
        var input = w.stock().resources().accounts().get(f.complete().inputCustody().materials().orElseThrow().accountId());
        var use = new StationStockUse.Repair(w.station().owner(), w.station().station(), input, f.complete(), f.prepared());
        var bindings = new ArrayList<PhysicalStackBinding>(); int slot = 0;
        for (var entry : input.lotQuantities().entrySet()) bindings.add(new PhysicalStackBinding(new SubjectId("binding:repair-" + slot), input.id(),
                new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(w.station().station().containerId(), slot++)), 1,
                w.stock().resources().lots().get(entry.getKey()).itemKind(), Map.of(entry.getKey(), entry.getValue()), Map.of()));
        var nativeUse = new StationStockNative(use, new ResourceStockLayout.Container(w.stock().owner(), (ResourceCustody.Container) input.custody(), w.installed().custody()), bindings);
        var request = new ResourceStockNativeChange.Prepared(w.stock().owner(), new OwnerOperationId(w.stock().owner(), OwnerOperationId.Kind.RESOURCE_NATIVE_PREPARE, 1), nativeUse, UUID.randomUUID(), "b".repeat(64));
        var publisher = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, HOME);
        var observed = new ResourceStockNativeChange.Observed(request, new OwnerOperationId(publisher, OwnerOperationId.Kind.RESOURCE_NATIVE_OUTCOME, 1),
                ResourceStockChange.Outcome.UNUSED, UUID.randomUUID(), request.fingerprint());
        var closed = new ResourceStockNativeChange.Closed(observed, new OwnerOperationId(publisher, OwnerOperationId.Kind.RESOURCE_NATIVE_CLOSED, 1));
        var cancelled = new EquipmentMaintenance.Cancelled(f.prepared(), new OwnerOperationId(HOUSE, OwnerOperationId.Kind.EQUIPMENT_MAINTENANCE_CANCELLED, 3), w.station(), Optional.of(closed));
        var result = ExactEquipmentCodec.snapshot(ExactEquipmentCodec.snapshot(target.apply(ExactEquipmentCodec.event(ExactEquipmentCodec.event(cancelled)))));
        assertFalse(result.nativePending()); assertEquals(f.prepared().before(), result.item());
        var noNative = new ResourceStockNativeChange.UnusedBeforeNative(request,
                new OwnerOperationId(w.stock().owner(), OwnerOperationId.Kind.RESOURCE_NATIVE_UNUSED, request.operation().sequence()));
        var beforeNative = new EquipmentMaintenance.Cancelled(f.prepared(), new OwnerOperationId(HOUSE, OwnerOperationId.Kind.EQUIPMENT_MAINTENANCE_CANCELLED, 3), w.station(), Optional.of(noNative));
        assertFalse(ExactEquipmentCodec.snapshot(ExactEquipmentCodec.snapshot(target.apply(beforeNative))).nativePending());
        assertEquals(f.prepared().claim(), result.reservation().orElseThrow(), "the owning producer still returns or retries its own loan");
        assertThrows(IllegalArgumentException.class, () -> result.apply(new EquipmentMaintenance.Applied(f.prepared(),
                new OwnerOperationId(HOUSE, OwnerOperationId.Kind.EQUIPMENT_MAINTENANCE_APPLIED, 4), f.complete().confirmTransformation())));
    }
}
