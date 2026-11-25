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
        assertEquals(2, StationDeliveryNeeds.read(RULES, state, stock, List.of(), List.of(), state.station().workerStation(), 1000, tick).stream()
                .filter(need -> need.route() instanceof CargoDeliveryNeed.Collect).map(need -> (CargoDeliveryNeed.Material) need.payload()).findFirst().orElseThrow().quantity());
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
        var person = new SettlementActivityState.Person(ResidentNutrition.nourishedAtTick(0, RULES.residentLife()), Optional.empty(), 0, Optional.of(job));
        var home = new SettlementActivityState(HOUSE, 0, Map.of(ACTOR, person), Optional.empty());
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME),
                new ResidentWorkPermissions(Map.of(ResidentWorkKind.PRODUCTION, Set.of(ACTOR))));
        var body = f.attendance().body();
        var actor = new ResourceStockColdChange.Actor(body, new ActorColdTravel.Vacancy(body.body().owner(), ActorColdTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
        var unfinished = new SettlementProductionReview.Input(person, f.attendance().authority(), body, f.stock(), economy, Optional.of(f.station()),
                Optional.empty(), Optional.empty(), Optional.of(actor), Optional.empty(), Optional.empty(), Optional.empty(), false, 1001, Optional.empty());
        assertTrue(SettlementProductionReview.review(home, unfinished).isEmpty(), "unfinished work retains the worker");
        for (long tick = 1002; tick < 1004; tick++) {
            var input = new SettlementProductionReview.Input(home.people().get(ACTOR), f.attendance().authority(), body, stock, economy, Optional.of(machine),
                    Optional.empty(), Optional.empty(), Optional.of(actor), Optional.empty(), Optional.empty(), Optional.empty(), false, tick, Optional.empty());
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
    @Test void appointmentApproachesUnsuppliedPortAndBindsOnlyCurrentInputAfterArrival() {
        var f = fixture(); var station = promisedStation(f, 2);
        var order = station.supply().orElseThrow();
        var origin = new SurfaceAnchor(new BlockPosition(100, 64, 0));
        var appointment = HouseholdProductionJob.approaching(f.attendance().authority().current().orElseThrow().request(), station.station(), order, origin, 0);
        var home = productionHome(appointment);
        var empty = ResourceStockState.fresh(f.stock().owner(), FungibleResourceLedger.empty(), f.stock().controllers(), f.stock().sources());
        var far = new ActorBodyOwnerState(new ActorBodyState(f.attendance().body().body().owner(),
                ActorLocation.standingOn(origin, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
        assertEquals(1, StationSupplyPlanning.workerTarget(RULES, List.of(station), empty, List.of(), List.of(workerProfile()), Set.of(), 0, 1),
                "a real supply promise can hire an approaching worker before INPUT/fuel arrive");
        home = productionStep(f, home, station, empty, far, false, Optional.empty(), 1).orElseThrow().apply(home);
        home = SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(home));
        assertTrue(home.people().get(ACTOR).production().orElseThrow().processing().isEmpty());
        assertEquals(station.station().workerStation(), home.people().get(ACTOR).production().orElseThrow().target());
        assertTrue(productionStep(f, home, station, empty, f.attendance().body(), false, Optional.empty(), 2).isEmpty(), "arrival cannot manufacture missing stock");
        assertTrue(productionStep(f, home, station, f.stock(), far, false, Optional.empty(), 3).isEmpty(), "supplied INPUT cannot replace physical arrival");
        var fresh = new SubjectId("lot:new-arrival");
        var input = ContainerResourceAccounts.id(station.station().custody(ActorContainerItemOrder.StationPort.INPUT));
        var lots = new HashMap<>(f.stock().resources().lots()); lots.remove(WHEAT); lots.put(fresh, new ResourceLot(fresh, HOME, "minecraft:wheat", 3, "current-delivery", List.of()));
        var accounts = new HashMap<>(f.stock().resources().accounts());
        accounts.put(input, new CustodyAccount(input, station.station().custody(ActorContainerItemOrder.StationPort.INPUT), Map.of(fresh, 3), Map.of()));
        var delivered = ResourceStockState.fresh(f.stock().owner(), new FungibleResourceLedger(lots, Map.of(), accounts, Map.of()), f.stock().controllers(), f.stock().sources());
        home = productionStep(f, home, station, delivered, f.attendance().body(), false, Optional.empty(), 4, true).orElseThrow().apply(home);
        var bound = home.people().get(ACTOR).production().orElseThrow();
        assertTrue(bound.awaitingSupply().isEmpty()); assertEquals(1, bound.operation().outputQuantity());
        assertEquals(Map.of(fresh, 3), bound.operation().inputCustody().materials().orElseThrow().lots());
        assertEquals(appointment.admission(), bound.admission());
        assertTrue(station.machine().operation().isEmpty(), "binding a job is not a station Start or a material effect");
    }
    @Test void cancelledAppointmentReleasesAndCompletedWorkKeepsOnlyARealSuccessorOrPreparation() {
        var f = fixture(); var next = promisedStation(f, 1);
        var job = HouseholdProductionJob.approaching(f.attendance().authority().current().orElseThrow().request(), next.station(), next.supply().orElseThrow(), next.station().workerStation(), 0)
                .active(HouseholdProductionJob.Phase.WORK, 0, 1);
        var empty = new ProductionStationOwnerState(next.owner(), HOME, next.station(), next.revision(), next.machine(), Optional.empty(), Optional.empty(), Long.MAX_VALUE);
        var cancelled = productionStep(f, productionHome(job), empty, f.stock(), f.attendance().body(), false, Optional.empty(), 2).orElseThrow().person().production().orElseThrow();
        assertEquals(SettlementActivityState.Stage.CLEARING, cancelled.stage());
        var active = new HouseholdProductionJob(job.admission(), next.station(), f.station().machine().operation().orElseThrow(), List.of(),
                new HouseholdProductionJob.StationOutput(f.station().machine().operation().orElseThrow().outputId()), SettlementActivityState.Stage.ACTIVE, 0,
                HouseholdProductionJob.Phase.WORK, next.station().workerStation(), Optional.empty(), 0, 1, Optional.empty());
        var waiting = active.waitingForOrder(10); var home = productionHome(waiting);
        assertTrue(productionStep(f, home, empty, f.stock(), f.attendance().body(), false, Optional.of(active.operation().id()), 11).isEmpty());
        var continued = productionStep(f, home, next, f.stock(), f.attendance().body(), false, Optional.empty(), 12, true).orElseThrow().person().production().orElseThrow();
        assertEquals(active.admission(), continued.admission()); assertTrue(continued.awaitingSupply().isPresent());
        var fedBoundary = productionStep(f, home, next, f.stock(), f.attendance().body(), true, Optional.empty(), 13).orElseThrow().person().production().orElseThrow();
        assertEquals(SettlementActivityState.Stage.CLEARING, fedBoundary.stage(), "an executable meal must be reachable between batches");
        assertEquals(SettlementActivityState.Stage.CLEARING, productionStep(f, home, empty, f.stock(), f.attendance().body(), false, Optional.empty(), 14, true)
                .orElseThrow().person().production().orElseThrow().stage(), "a speculative meal search cannot retain an idle production appointment");
        var noWork = productionStep(f, home, empty, f.stock(), f.attendance().body(), false, Optional.empty(), 14).orElseThrow().person().production().orElseThrow();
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
        return new SettlementActivityState(HOUSE, 0, Map.of(ACTOR, new SettlementActivityState.Person(ResidentNutrition.nourishedAtTick(0, RULES.residentLife()), Optional.empty(), 0, Optional.of(job))), Optional.empty());
    }
    private static Optional<SettlementActivityState.Changed> productionStep(Fixture f, SettlementActivityState home, ProductionStationOwnerState station, ResourceStockState stock,
            ActorBodyOwnerState body, boolean meal, Optional<ProductionOperation.Id> preparing, long tick) {
        return productionStep(f, home, station, stock, body, meal, preparing, tick, false);
    }
    private static Optional<SettlementActivityState.Changed> productionStep(Fixture f, SettlementActivityState home, ProductionStationOwnerState station, ResourceStockState stock,
            ActorBodyOwnerState body, boolean meal, Optional<ProductionOperation.Id> preparing, long tick, boolean mealPreparing) {
        var old = f.attendance().authority();
        var authority = new ResidentAuthorityState(old.owner(), old.death(), old.acceptedSequences(), old.permittedActivities(), old.generation(), old.current(), old.continuations(),
                old.pending(), old.lastCompleted(), Optional.of(workerProfile()));
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME), new ResidentWorkPermissions(Map.of(ResidentWorkKind.PRODUCTION, Set.of(ACTOR))));
        var actor = new ResourceStockColdChange.Actor(body, new ActorColdTravel.Vacancy(body.body().owner(), ActorColdTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
        return SettlementProductionReview.review(home, new SettlementProductionReview.Input(home.people().get(ACTOR), authority, body, stock, economy, Optional.of(station),
                Optional.empty(), Optional.empty(), Optional.of(actor), Optional.empty(), Optional.empty(), Optional.empty(), false, tick, Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(new SettlementProductionReview.AttendancePlan(RULES, preparing, meal, mealPreparing))));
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
        var working = review(f, ignited, supplied, 2, true);
        assertTrue(working.machine().operation().orElseThrow().progress().orElseThrow().running());
        var absent = review(f, working, supplied, 100, false);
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
    private static Fixture productFixture(String product, ProductionEquipment.Id equipment) {
        var base = fixture(); var recipe = RULES.production().recipes().stream().filter(value -> value.product().itemKind().equals(product)
                && !(value.outcome() instanceof ProductionRecipeOutcome.Repair)).findFirst().orElseThrow();
        var old = base.station().station();
        var spec = new ProductionStationSpec(old.id(), old.facilityId(), old.containerId(), equipment, recipe.capability(), old.workplaceId(),
                old.workerStation(), old.socketSurface(), old.facing(), List.of(0, 1), 2, OptionalInt.of(3), OptionalInt.empty());
        var declaration = ((ProductionOutputAuthority.Independent) base.station().machine().outputAuthority()).world();
        var station = ProductionStationOwnerState.fresh(declaration, HOME, spec);
        var lots = new TreeMap<SubjectId, ResourceLot>(); var inputLots = new TreeMap<SubjectId, Integer>(); var consume = new TreeMap<SubjectId, Integer>();
        ProductionRecipeInputs.select(recipe, kind -> 0L).forEach((kind, quantity) -> {
            var id = new SubjectId("lot:input-" + inputLots.size());
            lots.put(id, new ResourceLot(id, HOME, kind, quantity * 2, "finite-test-stock", List.of())); inputLots.put(id, quantity * 2); consume.put(id, quantity);
        });
        lots.put(COAL, new ResourceLot(COAL, HOME, "minecraft:coal", 2, "finite-test-fuel", List.of()));
        var input = new CustodyAccount(ContainerResourceAccounts.id(spec.custody(ActorContainerItemOrder.StationPort.INPUT)), spec.custody(ActorContainerItemOrder.StationPort.INPUT), inputLots, Map.of());
        var fuel = new CustodyAccount(ContainerResourceAccounts.id(spec.custody(ActorContainerItemOrder.StationPort.FUEL)), spec.custody(ActorContainerItemOrder.StationPort.FUEL), Map.of(COAL, 2), Map.of());
        var stock = ResourceStockState.fresh(base.stock().owner(), new FungibleResourceLedger(lots, Map.of(), Map.of(input.id(), input, fuel.id(), fuel), Map.of()),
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
        var person = new SettlementActivityState.Person(ResidentNutrition.nourishedAtTick(0, RULES.residentLife()), Optional.empty(), 0, Optional.of(job));
        var household = SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(new SettlementActivityState(HOUSE, 0, Map.of(ACTOR, person), Optional.empty())));
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME),
                new ResidentWorkPermissions(Map.of(ResidentWorkKind.PRODUCTION, Set.of(ACTOR))));
        var machineState = state; var materialsState = stock;
        java.util.function.Function<Optional<StationEquipmentOrigin>, SettlementProductionReview.Input> observation = proof -> new SettlementProductionReview.Input(person,
                f.attendance().authority(), f.attendance().body(), materialsState, economy, Optional.of(machineState), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), false, 10000, Optional.empty(), proof, Optional.of(restored.initial()), Optional.empty(), Optional.empty());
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
                10002, Optional.empty(), Optional.of((StationEquipmentOrigin) restored.source()), Optional.of(accepted), Optional.empty(), Optional.of(request));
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
        var vacancy = new ActorColdTravel.Vacancy(body.body().owner(), ActorColdTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0);
        var coldUse = new ColdEquipmentUse.Prepared(reservedItem.owner(), new OwnerOperationId(HOUSE, OwnerOperationId.Kind.EQUIPMENT_COLD_TRANSFER, 2),
                reservedItem.revision(), request.operation(), f.attendance().authority().current().orElseThrow(), body, vacancy, sourceUse);
        var completed = reservedItem.apply(coldUse).apply(new ColdEquipmentUse.Applied(coldUse, new ContainerColdLease(sourceUse, 1)))
                .apply(new ColdEquipmentUse.Closed(coldUse, true));
        var pendingJob = deliveryJob.equipment(delivery.progress(delivery.reservation(), Optional.of(coldUse)), HouseholdProductionJob.Phase.TAKE, 10002);
        var pendingPerson = person.withProduction(Optional.of(pendingJob));
        var pendingHome = new SettlementActivityState(HOUSE, 2, Map.of(ACTOR, pendingPerson), Optional.empty());
        var lateFeedback = new SettlementProductionReview.Input(pendingPerson, f.attendance().authority(), body, materialsState, economy,
                Optional.of(machineState), Optional.empty(), Optional.empty(), Optional.of(new ResourceStockColdChange.Actor(body, vacancy)),
                Optional.empty(), Optional.empty(), Optional.empty(), false, 10003, Optional.empty(), Optional.of((StationEquipmentOrigin) restored.source()),
                Optional.of(completed), Optional.empty(), Optional.of(coldUse));
        var progressed = SettlementProductionReview.review(pendingHome, lateFeedback).orElseThrow().apply(pendingHome).people().get(ACTOR).production().orElseThrow();
        assertEquals(HouseholdProductionJob.Phase.TO_DESTINATION, progressed.phase(), "a positively completed pickup cannot become another wait at its empty source");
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
                10003, Optional.empty(), Optional.of((StationEquipmentOrigin) restored.source()), Optional.of(claimed), Optional.empty(), Optional.empty());
        var yielded = SettlementProductionReview.review(household, raced);
        assertTrue(yielded.isPresent(), "a producer must vacate its output when its consumer already owns the pickup, instead of blocking that consumer");
        assertEquals(SettlementActivityState.Stage.RELEASING, yielded.orElseThrow().apply(household).people().get(ACTOR).production().orElseThrow().stage());
        var acknowledged = state.machine().acknowledgeOutput(restored);
        assertSame(acknowledged, acknowledged.acknowledgeOutput(restored));
        assertSame(state, review(f, state, stock, 10001, false), "an uncollected exact output cannot be cleared as an empty fungible port");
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
        assertTrue(state.supply().isEmpty());
        state = review(f, state, noFuel, 200, false); assertEquals(0, state.machine().operation().orElseThrow().progress().orElseThrow().completedMilliWork());
        assertTrue(state.pending().isEmpty()); var stock = f.stock();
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
        var f = fixture(); var state = review(f, f.station(), f.stock(), 0, true);
        var fuel = state.pending().orElseThrow().cold().orElseThrow(); assertInstanceOf(StationStockUse.Fuel.class, fuel.use());
        var publisher = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, HOME);
        var loading = f.stock().apply(new ResourceStockSourceChange.BeginLoad(fuel.source(),
                new OwnerOperationId(publisher, OwnerOperationId.Kind.RESOURCE_SOURCE_LOAD, f.stock().revision() + 1), ContainerExactImage.empty(f.stock().owner(), fuel.source().container())));
        assertThrows(IllegalArgumentException.class, () -> loading.apply(fuel), "source loading cannot race a pending COLD station debit");
        var stock = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(f.stock().apply(ResourceStockCodec.event(ResourceStockCodec.event(fuel)))));
        assertEquals(1, stock.resources().totalQuantity(HOME, "minecraft:coal")); assertEquals(0, stock.resources().totalQuantity(HOME, FoodCatalog.BREAD));
        state = review(f, state, stock, 1, true); assertTrue(state.pending().isEmpty());
        state = review(f, state, stock, 2, true); state = review(f, state, stock, 22, false);
        long work = state.machine().operation().orElseThrow().progress().orElseThrow().completedMilliWork(); assertEquals(20_000, work);
        state = review(f, state, stock, 200, false); assertEquals(work, state.machine().operation().orElseThrow().progress().orElseThrow().completedMilliWork());
        assertEquals(1, stock.resources().totalQuantity(HOME, "minecraft:coal"));
        for (long tick = 201; state.pending().isEmpty() && tick < 2000; tick += 20) state = review(f, state, stock, tick, true);
        var recipe = state.pending().orElseThrow().cold().orElseThrow(); assertInstanceOf(StationStockUse.Recipe.class, recipe.use());
        recipe.use().validate(RULES.production(), RULES.workCatalog(), stock.resources());
        stock = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(stock.apply(ResourceStockCodec.event(ResourceStockCodec.event(recipe)))));
        assertEquals(3, stock.resources().totalQuantity(HOME, "minecraft:wheat")); assertEquals(1, stock.resources().totalQuantity(HOME, FoodCatalog.BREAD)); assertSame(stock, stock.apply(recipe));
        state = review(f, state, stock, 2000, true); assertTrue(state.machine().operation().orElseThrow().transformed()); assertTrue(state.pending().isEmpty());
        assertSame(state, review(f, state, stock, 2100, true), "occupied output waits for real collection, never creates another product");
    }
    @Test void nativeRecipeKeepsUnconsumedInputAndRequiresItsCompleteActualPortBeforeImage() {
        var f = fixture(); var operation = f.station().machine().operation().orElseThrow();
        var recipe = RULES.production().require(operation.recipeId());
        long required = RULES.workCatalog().require(FoodCatalog.BREAD, WorkOperation.PRODUCE).workUnits();
        operation = operation.withProgress(WorkProgress.pending(required, 0).resume(0, 1000, required).pause(required));
        var input = f.stock().resources().accounts().get(((ProductionOperation.FungibleInput) operation.inputCustody()).accountId());
        var output = new ResourceLot(operation.outputId(), HOME, FoodCatalog.BREAD, recipe.outputForInput(3), "recipe:" + recipe.id().value(), List.of(WHEAT));
        var use = new StationStockUse.Recipe(f.station().owner(), f.station().station(), input, operation, output);
        var address = new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(f.station().station().containerId(), 0));
        var binding = new PhysicalStackBinding(new SubjectId("binding:input"), input.id(), address, 1, "minecraft:wheat", Map.of(WHEAT, 6), Map.of());
        var previous = new SubjectId("lot:previous-bread");
        var outputAccount = new CustodyAccount(use.outputAccount(), use.outputCustody(), Map.of(previous, 2), Map.of());
        var priorLedger = f.stock().resources().issue(new ResourceLot(previous, HOME, FoodCatalog.BREAD, 2, "earned", List.of()), outputAccount);
        var outputAddress = new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(f.station().station().containerId(), 1));
        var outputBinding = new PhysicalStackBinding(new SubjectId("binding:previous-output"), outputAccount.id(), outputAddress, 1, FoodCatalog.BREAD, Map.of(previous, 2), Map.of());
        var bound = priorLedger.rebind(input.id(), 1, List.of(binding)).rebind(outputAccount.id(), 1, List.of(outputBinding));
        var effect = new StationStockNative(use, new ResourceStockLayout.Container(f.stock().owner(), (ResourceCustody.Container) input.custody(), f.installed().custody()), List.of(binding, outputBinding));
        use.validate(RULES.production(), RULES.workCatalog(), bound);
        assertEquals(Set.of(new FungiblePhysicalObservation.Stack(address, "minecraft:wheat", 3), new FungiblePhysicalObservation.Stack(
                new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(f.station().station().containerId(), 1)), FoodCatalog.BREAD, 3)), Set.copyOf(effect.after()));
        var hot = io.farfrontier.palemirror.frontier.v3.model.OwnedStockFixtures.fresh(f.stock().owner(), bound, f.stock().controllers());
        var prepared = hot.prepareNative(UUID.randomUUID(), effect, "a".repeat(64), hot.nativeEffects().admitted());
        assertEquals(prepared, ResourceStockCodec.event(ResourceStockCodec.event(prepared)), "complete station use survives stock event recovery");
        hot = hot.apply(prepared);
        var physicalOwner = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, HOME);
        var observed = new ResourceStockNativeChange.Observed(prepared, new OwnerOperationId(physicalOwner, OwnerOperationId.Kind.RESOURCE_NATIVE_OUTCOME, prepared.operation().sequence()),
                ResourceStockChange.Outcome.APPLIED, UUID.randomUUID(), prepared.fingerprint());
        var closed = new ResourceStockNativeChange.Closed(observed, new OwnerOperationId(physicalOwner, OwnerOperationId.Kind.RESOURCE_NATIVE_CLOSED, prepared.operation().sequence()));
        hot = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(hot.apply(observed).apply(closed)));
        var pendingMachine = new ProductionStationOwnerState(f.station().owner(), HOME, f.station().station(), f.station().revision(),
                f.station().machine().replace(f.station().machine().operation().orElseThrow(), operation), f.station().worker(),
                Optional.of(new ProductionStationOwnerState.Effect(prepared.intentId(), use, Optional.empty(), Optional.of(effect), false)), required);
        assertFalse(pendingMachine.adopted(prepared.intentId(), use));
        var adopted = review(f, pendingMachine, hot, required, false);
        assertTrue(adopted.adopted(prepared.intentId(), use)); assertTrue(adopted.machine().operation().orElseThrow().transformed());
        assertEquals(closed, hot.nativeEffects().closed().get(prepared.operation().sequence()), "consumer adoption precedes resource receipt release");
        var retainedImage = effect.after();
        var next = effect.apply(f.stock().owner(), bound);
        assertEquals(retainedImage, effect.after(), "an APPLIED stock publication cannot rebuild the physical result from consumed inputs");
        assertEquals(3, next.totalQuantity(HOME, "minecraft:wheat")); assertEquals(3, next.totalQuantity(HOME, FoodCatalog.BREAD));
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
            var person = new SettlementActivityState.Person(ResidentNutrition.nourishedAtTick(0, RULES.residentLife()), Optional.empty(), 0, Optional.of(job));
            var home = new SettlementActivityState(HOUSE, 0, Map.of(ACTOR, person), Optional.empty());
            var away = new SurfaceAnchor(job.target().support().offset(2, 0, 0)); var physical = f.attendance().body().body().owner();
            var body = new ActorBodyOwnerState(new ActorBodyState(physical, ActorLocation.standingOn(away, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
            var cold = new ResourceStockColdChange.Actor(body, new ActorColdTravel.Vacancy(physical, ActorColdTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
            var parameters = new SettlementProductionReview.Input(person, f.attendance().authority(), body, stock, economy, Optional.of(f.station()),
                    Optional.empty(), Optional.empty(), Optional.of(cold), Optional.empty(), Optional.empty(), Optional.empty(), false, 1, Optional.empty());
            var moved = SettlementProductionReview.review(home, parameters).orElseThrow().apply(home);
            assertEquals(phase == HouseholdProductionJob.Phase.TAKE ? HouseholdProductionJob.Phase.TO_SOURCE : HouseholdProductionJob.Phase.TO_DESTINATION,
                    moved.people().get(ACTOR).production().orElseThrow().phase());
            var loan = new ResourceStockChange.Borrow(stock.owner(), new OwnerOperationId(HOUSE, OwnerOperationId.Kind.RESOURCE_BORROW, 1), HOUSE, grant);
            stock = stock.apply(loan); home = new SettlementActivityState(HOUSE, 0, Map.of(ACTOR, person), Optional.of(new SettlementActivityState.StockUse(ACTOR, loan)));
            parameters = new SettlementProductionReview.Input(person, f.attendance().authority(), body, stock, economy, Optional.of(f.station()),
                    Optional.empty(), Optional.empty(), Optional.of(cold), Optional.empty(), Optional.empty(), Optional.empty(), false, 1, Optional.empty());
            var change = SettlementProductionReview.review(home, parameters).orElseThrow();
            var recovered = SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(SettlementActivityCodec.event(SettlementActivityCodec.event(change)).apply(home)));
            var release = assertInstanceOf(ResourceStockChange.Release.class, recovered.stock().orElseThrow().request());
            var released = stock.apply(release); assertFalse(released.access().containsKey(HOUSE)); assertEquals(ledger, released.resources());
            assertEquals(moved.people().get(ACTOR).production(), recovered.people().get(ACTOR).production());
        }
    }

    @Test void aSuppliedBatchCanStartWithOneFuelUnitWithoutFillingItsSingleSlotForTheWholeOperation() {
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
        assertTrue(StationSupplyPlanning.ready(RULES, station, stock, List.of(), 1000, 0),
                "a real ignitable first fuel unit must let the worker start and free the slot for subsequent delivery");
        var unfuelled = ResourceStockState.fresh(stock.owner(), resources.destroy(fuel.id(), Map.of(COAL, 1), Map.of()), stock.controllers(), stock.sources());
        assertFalse(StationSupplyPlanning.ready(RULES, station, unfuelled, List.of(), 1000, 0), "no fuel cannot authorize a powered operation");
        var missingInput = ResourceStockState.fresh(stock.owner(), resources.destroy(input.id(), Map.of(WHEAT, 1), Map.of()), stock.controllers(), stock.sources());
        assertTrue(StationSupplyPlanning.ready(RULES, station, missingInput, List.of(), 1000, 0), "losing the last wheat must not block the twenty complete supplied batches");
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
        assertTrue(ProductionFuelPolicy.nextDelivery(RULES.production(), work, recipe, ProductionStations.Machine.installed(spec.id()), spec,
                incompatibleOnly, HOME, List.of(storage), 10, 0).isEmpty(), "another fuel must wait until the occupied slot clears");
        var full = ledger.transfer(id, portId, Map.of(spare, 62), Map.of());
        assertTrue(ProductionFuelPolicy.nextDelivery(RULES.production(), work, recipe, ProductionStations.Machine.installed(spec.id()), spec,
                full, HOME, List.of(storage), 1, 0).isEmpty());
        assertEquals(0, new ColdContainerCapacity(capacity.publisher(), capacity.source(), capacity.layout(), Set.of(spec.fuelSlot().orElseThrow()))
                .remaining(ledger, port, "minecraft:oak_planks"));
    }
    @Test void exhaustedBakeryRefuelsThroughActualStockLoansAndRecoveryWithoutLosingPaidWorkOrCarriedFuel() {
        var f = fixture(); var spec = f.station().station(); var operation = f.station().machine().operation().orElseThrow();
        var progress = WorkProgress.pending(640, 0).resume(0, 1000, 200).pause(200); var partial = operation.withProgress(progress);
        var station = new ProductionStationOwnerState(f.station().owner(), HOME, spec, f.station().revision(), f.station().machine().replace(operation, partial),
                f.station().worker(), Optional.empty(), 200);
        var grant = station.worker().orElseThrow(); var depot = new SubjectId("container:wood"); var custody = new ResourceCustody.Container(depot);
        var depotAccount = ContainerResourceAccounts.id(custody); var pocket = new SubjectId("custody:refuelling"); var slot = new ActorItemSlot.Pocket(0);
        var contact = new SurfaceAnchor(new BlockPosition(-4, 64, 0)); var fuelPort = spec.custody(ActorContainerItemOrder.StationPort.FUEL);
        var fuelAccount = ContainerResourceAccounts.id(fuelPort); var output = spec.custody(ActorContainerItemOrder.StationPort.OUTPUT);
        var take = new ActorContainerItemOrder(operation.orderId(), ACTOR, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(depotAccount, custody, pocket, new ResourceCustody.Actor(ACTOR), Optional.empty(), "minecraft:oak_log", Map.of(COAL, 2)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(depot), contact, slot, 300, 1);
        var place = new ActorContainerItemOrder(operation.orderId(), ACTOR, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(pocket, new ResourceCustody.Actor(ACTOR), fuelAccount, fuelPort, Optional.empty(), "minecraft:oak_log", Map.of(COAL, 2)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(spec, ActorContainerItemOrder.StationPort.FUEL), spec.workerStation(), slot, 302, 1);
        var collect = new ActorContainerItemOrder(operation.orderId(), ACTOR, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(ContainerResourceAccounts.id(output), output, new SubjectId("custody:bread"), new ResourceCustody.Actor(ACTOR),
                        Optional.empty(), FoodCatalog.BREAD, Map.of(operation.outputId(), 1)), new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(spec, ActorContainerItemOrder.StationPort.OUTPUT),
                spec.workerStation(), slot, 2, 1);
        var deliver = new ActorContainerItemOrder(operation.orderId(), ACTOR, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(new SubjectId("custody:bread"), new ResourceCustody.Actor(ACTOR), depotAccount, custody, Optional.empty(), FoodCatalog.BREAD, Map.of(operation.outputId(), 1)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(depot), contact, slot, 4, 1);
        var job = new HouseholdProductionJob(grant.request(), spec, operation, List.of(), new HouseholdProductionJob.Trip(collect, deliver),
                SettlementActivityState.Stage.ACTIVE, 0, HouseholdProductionJob.Phase.WORK, contact, Optional.empty(), 200, 1, Optional.empty());
        var originalInput = f.stock().resources().accounts().get(((ProductionOperation.FungibleInput) operation.inputCustody()).accountId());
        var ledger = new FungibleResourceLedger(Map.of(WHEAT, f.stock().resources().lots().get(WHEAT), COAL, new ResourceLot(COAL, HOME, "minecraft:oak_log", 6, "actual-timber", List.of())),
                Map.of(), Map.of(originalInput.id(), originalInput, depotAccount, new CustodyAccount(depotAccount, custody, Map.of(COAL, 6), Map.of())), Map.of());
        var stock = ResourceStockState.fresh(f.stock().owner(), ledger, f.stock().controllers(),
                ResourceStockSources.fresh(List.of(ResourceStockSource.fresh(f.stock().owner(), spec.containerId()), ResourceStockSource.fresh(f.stock().owner(), depot))));
        var person = new SettlementActivityState.Person(ResidentNutrition.nourishedAtTick(0, RULES.residentLife()), Optional.empty(), 0, Optional.of(job));
        var home = new SettlementActivityState(HOUSE, 0, Map.of(ACTOR, person), Optional.empty());
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME), new ResidentWorkPermissions(Map.of(ResidentWorkKind.PRODUCTION, Set.of(ACTOR))));
        var offer = Optional.of(new HouseholdProductionJob.Trip(take, place));
        var initialBody = f.attendance().body(); var initialPhysical = initialBody.body().owner();
        var initialActor = new ResourceStockColdChange.Actor(initialBody, new ActorColdTravel.Vacancy(initialPhysical, ActorColdTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
        var reserved = ResourceStockState.fresh(stock.owner(), ledger.reserve(new ClaimAllocation(new SubjectId("claim:earlier-wood-use"), new SubjectId("resident:other"), HOME,
                "minecraft:oak_log", 6, Map.of(COAL, 6), ClaimPurpose.EXTERNAL_RESERVATION), depotAccount), stock.controllers(), stock.sources());
        assertTrue(SettlementProductionReview.review(home, new SettlementProductionReview.Input(person, f.attendance().authority(), initialBody, reserved, economy,
                Optional.of(station), Optional.empty(), Optional.empty(), Optional.of(initialActor), Optional.empty(), Optional.empty(), Optional.empty(), false, 201, offer)).isEmpty(),
                "a fuel proposal prepared before another reservation cannot replace the retained baking job");
        for (int step = 0; step < 16; step++) {
            person = home.people().get(ACTOR); var retained = person.production().orElseThrow();
            var physical = f.attendance().body().body().owner();
            var body = new ActorBodyOwnerState(new ActorBodyState(physical, ActorLocation.standingOn(retained.target(), ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty()), Optional.empty());
            var actor = new ResourceStockColdChange.Actor(body, new ActorColdTravel.Vacancy(physical, ActorColdTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
            var cold = Optional.<ResourceStockColdChange.Transfer>empty(); var use = home.stock().orElse(null);
            if (use != null && use.request() instanceof ResourceStockChange.Borrow access && stock.accepted(access)) {
                var order = retained.interaction(); var source = stock.sources().containers().get(order.containerEndpoint().containerId());
                var capacity = order.direction() == ActorContainerItemOrder.Direction.PLACE ? Optional.of(new ColdContainerCapacity(
                        new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, HOME), source, spec.compartmentLayout(), Set.of())) : Optional.<ColdContainerCapacity>empty();
                cold = Optional.of(new ResourceStockColdChange.Transfer(stock.owner(), new OwnerOperationId(HOUSE, OwnerOperationId.Kind.RESOURCE_TRANSFER,
                        stock.operationSequences().getOrDefault(new ResourceStockState.Requester(HOUSE, OwnerOperationId.Kind.RESOURCE_TRANSFER), 0L) + 1), access, actor, order, source, capacity));
            }
            var input = new SettlementProductionReview.Input(person, f.attendance().authority(), body, stock, economy, Optional.of(station), Optional.empty(), Optional.empty(),
                    Optional.of(actor), cold, Optional.empty(), Optional.empty(), false, 201 + step, offer);
            var event = SettlementProductionReview.review(home, input).orElseThrow();
            home = SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(SettlementActivityCodec.event(SettlementActivityCodec.event(event)).apply(home)));
            offer = Optional.empty();
            var request = home.stock().map(SettlementActivityState.StockUse::request).orElse(null);
            if (request != null && !stock.accepted(request)) stock = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(stock.apply(ResourceStockCodec.event(ResourceStockCodec.event(request)))));
            var next = home.people().get(ACTOR).production().orElseThrow();
            assertEquals(operation, next.operation(), "refuelling must retain the same station operation, not restart input work");
            if (next.phase() == HouseholdProductionJob.Phase.PLACE) assertThrows(IllegalArgumentException.class, () -> next.refuelUnused(220), "carried fuel cannot be discarded as an unused pickup");
            if (next.phase() == HouseholdProductionJob.Phase.WORK && home.stock().isEmpty()) break;
        }
        var done = home.people().get(ACTOR).production().orElseThrow();
        assertEquals(HouseholdProductionJob.Phase.WORK, done.phase()); assertTrue(done.refuelling().isEmpty()); assertTrue(done.transitionSequence() > job.transitionSequence());
        assertTrue(stock.access().isEmpty()); assertEquals(2, stock.resources().unclaimedQuantity(fuelAccount, HOME, "minecraft:oak_log"));
        assertEquals(4, stock.resources().unclaimedQuantity(depotAccount, HOME, "minecraft:oak_log")); assertFalse(stock.resources().accounts().containsKey(pocket));
        assertEquals(0, stock.resources().totalQuantity(HOME, FoodCatalog.BREAD)); assertEquals(progress, station.machine().operation().orElseThrow().progress().orElseThrow());
        var bytes = SettlementActivityCodec.snapshot(home); bytes[0] = 4;
        assertThrows(java.io.UncheckedIOException.class, () -> SettlementActivityCodec.snapshot(bytes), "old layouts are rejected under the fresh-world policy");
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

        var waiting = ProductionStationReview.review(w.station(), w.stock(), Optional.of(w.attendance()), w.installed(), RULES.production(), RULES.workCatalog(), RULES.tools(), tick, Optional.of(f.target())).orElseThrow();
        assertTrue(waiting.pending().isEmpty(), "paid work alone cannot change an unfenced exact target");
        var target = ExactEquipmentCodec.snapshot(ExactEquipmentCodec.snapshot(f.target().apply(f.prepared())));
        assertTrue(target.nativePending());
        assertThrows(IllegalArgumentException.class, () -> target.apply(new ExactEquipmentChange.Release(target.owner(),
                new OwnerOperationId(HOUSE, OwnerOperationId.Kind.EQUIPMENT_RELEASE, 3), f.prepared().claim().operation())));
        var effect = ProductionStationReview.review(w.station(), w.stock(), Optional.of(w.attendance()), w.installed(), RULES.production(), RULES.workCatalog(), RULES.tools(), tick, Optional.of(target)).orElseThrow();
        var station = effect.apply(w.station()); var use = (StationStockUse.Repair) station.pending().orElseThrow().use();
        use.validate(RULES.production(), RULES.workCatalog(), w.stock().resources());
        var stock = w.stock().apply(station.pending().orElseThrow().cold().orElseThrow());
        station = ProductionStationOwnerCodec.snapshot(ProductionStationOwnerCodec.snapshot(station));
        station = ProductionStationReview.review(station, stock, Optional.of(w.attendance()), w.installed(), RULES.production(), RULES.workCatalog(), RULES.tools(), tick + 1, Optional.of(target)).orElseThrow().apply(station);
        var applied = new EquipmentMaintenance.Applied(f.prepared(), new OwnerOperationId(HOUSE, OwnerOperationId.Kind.EQUIPMENT_MAINTENANCE_APPLIED, 3), station.machine().operation().orElseThrow());
        var repaired = ExactEquipmentCodec.snapshot(ExactEquipmentCodec.snapshot(target.apply(ExactEquipmentCodec.event(ExactEquipmentCodec.event(applied)))));
        assertEquals(f.prepared().after(), repaired.item()); assertFalse(repaired.nativePending());
        assertEquals(repaired, repaired.apply(applied), "repeated completion cannot restore condition twice");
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
        var person = new SettlementActivityState.Person(ResidentNutrition.nourishedAtTick(0, RULES.residentLife()), Optional.empty(), 0, Optional.of(job));
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME),
                new ResidentWorkPermissions(Map.of(ResidentWorkKind.PRODUCTION, Set.of(ACTOR))));
        var inputFacts = new SettlementProductionReview.Input(person, w.attendance().authority(), w.attendance().body(), w.stock(), economy, Optional.of(w.station()),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, 1, Optional.empty(), Optional.empty(), Optional.of(f.target()),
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
