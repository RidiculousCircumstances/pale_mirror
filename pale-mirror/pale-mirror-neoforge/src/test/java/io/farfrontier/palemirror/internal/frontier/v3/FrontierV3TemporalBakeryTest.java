package io.farfrontier.palemirror.internal.frontier.v3;

import com.google.gson.Gson;
import com.sun.net.httpserver.HttpServer;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.process.temporal.BreadWorkflowProtocol.*;
import java.net.*;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3TemporalBakeryTest {
    @Test void cancellationBeforeStationAdmissionDoesNotPoisonItsRetryAndRestartKeepsThatAttempt(@TempDir Path directory) throws Exception {
        try (var bridge = new Bridge()) {
            var path = directory.resolve("cancelled-before-admission.json");
            var station = station(0); var order = order(station, "lot:retry-before-admission");
            var pilot = pilot(path, bridge);
            try {
                assertTrue(pilot.submit(station, order));
                await(pilot, () -> pilot.prepare(station).filter(order::equals).isPresent());
                var first = bridge.orders.values().iterator().next();
                bridge.stages.put(order.output().value(), Stage.CANCELLED);
                await(pilot, () -> !pilot.manages(station));
                // No station command was admitted: its physical revision and
                // material/output identity are unchanged, but this is new work.
                bridge.stages.put(order.output().value(), Stage.SUPPLY);
                assertTrue(pilot.submit(station, order));
                await(pilot, () -> pilot.prepare(station).filter(order::equals).isPresent());
                assertEquals(2, bridge.orders.size());
                var retry = bridge.orders.values().stream().filter(value -> !value.workflowId().equals(first.workflowId())).findFirst().orElseThrow();
                assertEquals(first.plan(), retry.plan());
                assertEquals(Stage.CANCELLED, bridge.terminal.get(first.workflowId()));
                pilot.close();
                var restored = pilot(path, bridge);
                try {
                    await(restored, () -> restored.prepare(station).filter(order::equals).isPresent());
                    assertEquals(2, bridge.orders.size(), "recovery/HTTP retries must reuse the saved execution, not create another one");
                } finally { restored.close(); }
            } finally { pilot.close(); }
        }
    }
    @Test void onlyConfirmedDirectTakesCountAndReplayCannotDeliverTheSamePortionTwice(@TempDir Path directory) throws Exception {
        try (var bridge = new Bridge()) {
            var path = directory.resolve("direct-meal.json"); var state = station(0); var output = order(state, "lot:direct-meal");
            var actor = new SubjectId("resident:direct-diner");
            var pilot = pilot(path, bridge); pilot.submit(state, output);
            pilot.mealDelivered(directMeal(state, output, actor, ResidentMeal.Phase.TAKE), actor); pilot.close();
            assertEquals(0, JSON.fromJson(java.nio.file.Files.readString(path), com.google.gson.JsonArray.class)
                    .get(0).getAsJsonObject().get("stored").getAsInt(), "a TAKE intention is not delivery");
            var carried = directMeal(state, output, actor, ResidentMeal.Phase.CLEAR_ACCESS);
            var resumed = pilot(path, bridge); resumed.mealDelivered(carried, actor); resumed.mealDelivered(carried, actor); resumed.close();
            var replayed = pilot(path, bridge); replayed.mealDelivered(carried, actor); replayed.close();
            var saved = JSON.fromJson(java.nio.file.Files.readString(path), com.google.gson.JsonArray.class).get(0).getAsJsonObject();
            assertEquals(2, saved.get("stored").getAsInt());
            assertEquals(1, saved.getAsJsonArray("receipts").size());
        }
    }
    @Test void aConfirmedTransportPickupClosesDispatchOnceAcrossRestartButBorrowDoesNot(@TempDir Path directory) throws Exception {
        try (var bridge = new Bridge()) {
            var path = directory.resolve("transport-output.json"); var station = station(0); var output = order(station, "lot:transport");
            var actor = new SubjectId("resident:transport"); var mission = new SubjectId("mission:transport");
            var client = new CanonicalOwnerId(BOOT.worldId(), CanonicalOwnerId.Kind.TRANSPORT, HOME);
            var stockOwner = new CanonicalOwnerId(BOOT.worldId(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME);
            var acquire = new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(BOOT.worldId(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor),
                    new OwnerOperationId(client, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                    new ResidentAuthorityChange.Activity(ActorActivityKind.GROUP_MEMBER, mission,
                        ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.GROUP_MEMBER).interruption()), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
            var access = new ResourceStockChange.Borrow(stockOwner, new OwnerOperationId(client, OwnerOperationId.Kind.RESOURCE_BORROW, 1), client,
                    new ResidentAuthorityState.Grant(acquire, acquire.successor()));
            var custody = station.station().custody(ActorContainerItemOrder.StationPort.OUTPUT); var account = ContainerResourceAccounts.id(custody);
            var ledger = new FungibleResourceLedger(Map.of(output.output(), new ResourceLot(output.output(), HOME, FoodCatalog.BREAD, 2, "baked", List.of())), Map.of(),
                    Map.of(account, new CustodyAccount(account, custody, Map.of(output.output(), 2), Map.of())), Map.of());
            var port = new ShipmentEndpoint.ProductionPort(HOME, station.station(), ActorContainerItemOrder.StationPort.OUTPUT, station.station().workerStation());
            var order = new ActorContainerItemOrder(mission, actor, ActorContainerItemOrder.Direction.TAKE,
                    new ActorContainerItemOrder.Portion.Fungible(account, custody, new SubjectId("custody:transport"), new ResourceCustody.Actor(actor), Optional.empty(), FoodCatalog.BREAD, Map.of(output.output(), 2)),
                    port.pickupPort(), port.station(), new ActorItemSlot.Pocket(0), 1, 1);
            var stock = ResourceStockState.fresh(stockOwner, ledger, Map.of(client, Set.of(ActorActivityKind.GROUP_MEMBER)),
                    ResourceStockSources.fresh(List.of(ResourceStockSource.fresh(stockOwner, port.containerId())))).apply(access);
            var physical = new CanonicalOwnerId(BOOT.worldId(), CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, actor);
            var body = new ActorBodyState(physical, ActorLocation.standingOn(order.station(), ActorKind.RESIDENT,
                    io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty());
            var coldActor = new ResourceStockColdChange.Actor(new ActorBodyOwnerState(body, Optional.empty()),
                    new ActorColdTravel.Vacancy(physical, ActorColdTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0));
            var take = new ResourceStockColdChange.Transfer(stockOwner, new OwnerOperationId(client, OwnerOperationId.Kind.RESOURCE_TRANSFER, 1), access,
                    coldActor, order, stock.sources().containers().get(port.containerId()));
            var pilot = pilot(path, bridge); pilot.submit(station, output);
            pilot.outputPickedUp(access, stock); pilot.outputPickedUp(take, stock); pilot.close();
            assertEquals(0, JSON.fromJson(java.nio.file.Files.readString(path), com.google.gson.JsonArray.class).get(0).getAsJsonObject().get("stored").getAsInt());
            var transferred = stock.apply(take);
            assertEquals(2, transferred.resources().accounts().get(((ActorContainerItemOrder.Portion.Fungible) order.portion()).destinationAccountId()).lotQuantities().get(output.output()));
            var resumed = pilot(path, bridge); resumed.outputPickedUp(take, transferred); resumed.outputPickedUp(take, transferred); resumed.close();
            var replayed = pilot(path, bridge); replayed.outputPickedUp(take, transferred); replayed.close();
            var saved = JSON.fromJson(java.nio.file.Files.readString(path), com.google.gson.JsonArray.class).get(0).getAsJsonObject();
            assertEquals(2, saved.get("stored").getAsInt()); assertEquals(1, saved.getAsJsonArray("receipts").size());
        }
    }

    private static SettlementActivityState directMeal(ProductionStationOwnerState station, StationSupplyOrder output, SubjectId actor, ResidentMeal.Phase phase) {
        var house = new CanonicalOwnerId(BOOT.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, HOME);
        var authority = new CanonicalOwnerId(BOOT.worldId(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor);
        var claim = new SubjectId("claim:direct-meal");
        var admission = new ResidentAuthorityChange.Acquire(authority, new OwnerOperationId(house, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1),
                0, Optional.empty(), new ResidentAuthorityChange.Activity(ActorActivityKind.MEAL, claim,
                    ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.MEAL).interruption()), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var custody = station.station().custody(ActorContainerItemOrder.StationPort.OUTPUT);
        var account = ContainerResourceAccounts.id(custody); var pocket = new ActorItemSlot.Pocket(0);
        var cargo = new SubjectId("custody:direct-diner"); var lots = Map.of(output.output(), 2);
        var endpoint = new ShipmentEndpoint.ProductionPort(HOME, station.station(), ActorContainerItemOrder.StationPort.OUTPUT, station.station().workerStation());
        var supply = new ActorContainerItemOrder(claim, actor, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(account, custody, cargo, new ResourceCustody.Actor(actor), Optional.empty(), FoodCatalog.BREAD, lots),
                endpoint.pickupPort(), station.station().workerStation(), pocket, 1, 1);
        var meal = new ResidentMeal(actor, HOME, new ResidentFoodSource.Storage(HOME, station.station().containerId(), account, pocket),
                station.station().workerStation(), new MealDestination.DiningArea(BOOT.settlements().getFirst().structures().getFirst().id(), "main"), cargo,
                new FoodPortion(FoodCatalog.BREAD, BOOT.ruleset().residentLife().foods().require(FoodCatalog.BREAD).nutritionPerItem(), lots),
                claim, Optional.empty(), phase, 0, Optional.empty(), Optional.empty(), Optional.empty(), admission.successor());
        var activity = new SettlementActivityState.Meal(admission, meal, supply, SettlementActivityState.Stage.ACTIVE, 0,
                station.station().workerStation(), station.station().workerStation(), Optional.empty());
        return new SettlementActivityState(house, 1, Map.of(actor, new SettlementActivityState.Person(
                ResidentNutrition.nourishedAtTick(0, BOOT.ruleset().residentLife()), Optional.of(activity), 0)), Optional.empty());
    }
    @Test void nextSupplyDoesNotHideThePreviousOutputGrant(@TempDir Path directory) throws Exception {
        try (var bridge = new Bridge()) {
            var pilot = pilot(directory.resolve("prefetch.json"), bridge);
            try {
                var first = station(0); var a = order(first, "lot:dispatching");
                pilot.submit(first, a); bridge.stages.put(a.output().value(), Stage.STORE);
                await(pilot, () -> !pilot.manages(first));
                var house = new CanonicalOwnerId(BOOT.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, HOME);
                var authority = new CanonicalOwnerId(BOOT.worldId(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, new SubjectId("resident:old-baker"));
                var acquire = new ResidentAuthorityChange.Acquire(authority, new OwnerOperationId(house, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                        new ResidentAuthorityChange.Activity(ActorActivityKind.PRODUCTION, new SubjectId("work:old-baking"), ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.PRODUCTION).interruption()),
                        ResidentAuthorityChange.Admission.VACANT, Optional.empty());
                var grant = ResidentAuthorityState.vacant(authority, Map.of(house, Set.of(ActorActivityKind.PRODUCTION))).opened(acquire).completed().current().orElseThrow();
                var operation = new ProductionOperation(new ProductionOperation.Id(new SubjectId("production:old")), first.station().id(), grant.execution().activityOwnerId(), BakeryRecipes.BREAD,
                        new ProductionOperation.FungibleInput(new SubjectId("custody:input"), Map.of(new SubjectId("lot:wheat"), 6), Map.of()), a.output(), 6, 2,
                        Optional.of(WorkProgress.pending(640, 0).resume(0, 1000, 640).pause(640)), false, new ProductionOperation.SettlementInitiator(HOME), Optional.empty());
                var machine = first.machine().start(operation).completeRecipe(operation);
                var dispatch = new ProductionStationOwnerState(first.owner(), HOME, first.station(), 10, machine, Optional.of(grant), Optional.empty(), Long.MAX_VALUE);
                var b = order(dispatch, "lot:prefetched"); pilot.submit(dispatch, b);
                await(pilot, () -> pilot.prepare(dispatch).filter(b::equals).isPresent());
                var staged = dispatch.prepared(b).apply(dispatch);
                assertTrue(allowsNeed(pilot, staged, collect(staged)), "new SUPPLY cannot withhold old STORE pickup");
                assertFalse(pilot.allowsWork(staged), "old STORE cannot authorize new baking");
                assertTrue(pilot.allowsAppointment(staged), "SUPPLY permits parallel approach, without authorizing Start");
                var port = new ShipmentEndpoint.ProductionPort(HOME, staged.station(), ActorContainerItemOrder.StationPort.INPUT, staged.station().workerStation());
                var delivery = new CargoDeliveryNeed(staged.owner(), new SubjectId("delivery:next-input"), new CargoDeliveryNeed.Supply(port), new CargoDeliveryNeed.Material("minecraft:wheat", 6));
                assertTrue(allowsNeed(pilot, staged, delivery));
                bridge.stages.put(b.output().value(), Stage.BAKE);
                await(pilot, () -> pilot.allowsWork(staged));
                assertTrue(allowsNeed(pilot, staged, collect(staged)), "independent grants must survive asynchronous next-stage publication");
                assertTrue(allowsNeed(pilot, staged, delivery), "BAKE permits replenishing INPUT while the current batch runs");
                assertTrue(pilot.allowsOutputLots(staged.owner(), Set.of(a.output())), "an old exact manifest is still permitted");
                assertFalse(pilot.allowsOutputLots(staged.owner(), Set.of(a.output(), b.output())),
                        "a prepared offer must recheck its manifest after a newer resource publication");
                var stock = OwnedStockFixtures.fresh(new CanonicalOwnerId(BOOT.worldId(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME),
                        outputStock(staged, Set.of(a.output(), b.output())), Map.of(house, Set.of(ActorActivityKind.MEAL)));
                var outputAccount = ContainerResourceAccounts.id(staged.station().custody(ActorContainerItemOrder.StationPort.OUTPUT));
                assertEquals(Map.of(b.output(), 1), pilot.withheldOutput(stock, List.of(staged.station())).get(outputAccount),
                        "a direct diner may use confirmed old output while newer unconfirmed output remains withheld");
                assertTrue(pilot.allowsNeed(staged, collect(staged), outputStock(staged, Set.of(a.output(), b.output()))),
                        "a partial collection can use the older confirmed lot; the newer lot stays withheld");
                bridge.stages.put(b.output().value(), Stage.STORE);
                await(pilot, () -> pilot.allowsOutputLots(staged.owner(), Set.of(a.output(), b.output())));
                assertTrue(pilot.withheldOutput(stock, List.of(staged.station())).isEmpty());

                var wrongPort = new CargoDeliveryNeed(staged.owner(), delivery.id(), new CargoDeliveryNeed.Supply(new ShipmentEndpoint.ProductionPort(
                        HOME, staged.station(), ActorContainerItemOrder.StationPort.OUTPUT, staged.station().workerStation())), delivery.payload());
                assertFalse(allowsNeed(pilot, staged, wrongPort), "BAKE does not authorize arbitrary non-input supplies");
            } finally { pilot.close(); }
        }
    }
    @Test void workflowWaitingForCancellationDoesNotWithholdReleasedInputs(@TempDir Path directory) throws Exception {
        try (var bridge = new Bridge()) {
            var pilot = pilot(directory.resolve("released-inputs.json"), bridge);
            try {
                var station = station(0);
                var stopped = order(station, "lot:withdrawn-bread");
                pilot.submit(station, stopped);
                assertTrue(pilot.manages(station));
                var port = new ShipmentEndpoint.ProductionPort(HOME, station.station(), ActorContainerItemOrder.StationPort.INPUT, station.station().workerStation());
                var release = new CargoDeliveryNeed(station.owner(), new SubjectId("delivery:released-grain"),
                        new CargoDeliveryNeed.Collect(port), new CargoDeliveryNeed.Material("minecraft:wheat", 3));
                assertTrue(pilot.allowsNeed(station, release, FungibleResourceLedger.empty()));
                assertFalse(pilot.allowsNeed(station.prepared(stopped).apply(station), release, FungibleResourceLedger.empty()));
            } finally {
                pilot.close();
            }
        }
    }
    private static final Gson JSON = new Gson();
    private static final FrontierBootstrap BOOT = FrontierBootstrapper.create(new WorldId("test:bread-pipeline"), 140);
    private static final SubjectId HOME = BOOT.settlements().getFirst().id();
    private static final UUID INCARNATION = UUID.randomUUID();
    private static ProductionStationOwnerState station(long revision) {
        return station(HOME, revision, "bakery");
    }
    private static ProductionStationOwnerState station(SubjectId home, long revision, String name) {
        var at = SurfaceAnchor.at(0, 70, 0);
        var spec = new ProductionStationSpec(new SubjectId("station:" + name), new SubjectId("facility:" + name), new SubjectId("container:" + name), ProductionEquipment.BENCH,
                ProductionStationSpec.Capability.BAKING, new ProductionStationSpec.WorkplaceId("bakery"), at, SurfaceAnchor.at(0, 70, 1), FacilityFacing.NORTH, 0, 1, 2);
        var registration = new WorldRegistration(new CanonicalOwnerId(BOOT.worldId(), CanonicalOwnerId.Kind.WORLD_REGISTRATION, new SubjectId("world:pipeline")), INCARNATION, 140, "a".repeat(64));
        var state = ProductionStationOwnerState.fresh(registration, home, spec);
        return new ProductionStationOwnerState(state.owner(), home, spec, revision, state.machine(), Optional.empty(), Optional.empty(), Long.MAX_VALUE);
    }
    private static StationSupplyOrder order(ProductionStationOwnerState state, String lot) {
        return new StationSupplyOrder(state.owner(), state.revision() + 1, BakeryRecipes.BREAD, 2, Map.of("minecraft:wheat", 6), Optional.empty(), new SubjectId(lot));
    }
    /** Controlled peer models only stage publications. Real Temporal workflow
     * ordering/replay is checked in BreadWorkflowTest, not fabricated here. */
    private static final class Bridge implements AutoCloseable {
        final Map<String, Stage> stages = new ConcurrentHashMap<>();
        final Map<String, Order> orders = new ConcurrentHashMap<>();
        final Map<String, Stage> terminal = new ConcurrentHashMap<>();
        final java.util.concurrent.CountDownLatch storeSignal = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch storeResponse = new java.util.concurrent.CountDownLatch(1);
        final HttpServer server;
        Bridge() throws Exception {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", request -> {
                if (request.getRequestURI().getPath().equals("/observed")) {
                    storeSignal.countDown();
                    try { storeResponse.await(4, java.util.concurrent.TimeUnit.SECONDS); }
                    catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
                    // The workflow closed after receiving the signal, but the
                    // game never obtained a successful signal response.
                    request.sendResponseHeaders(503, -1);
                    request.close();
                    return;
                }
                var order = JSON.fromJson(new String(request.getRequestBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8), Order.class);
                var original = orders.computeIfAbsent(order.workflowId(), ignored -> order);
                var stage = terminal.getOrDefault(order.workflowId(), stages.getOrDefault(order.output(), Stage.SUPPLY));
                if (Set.of(Stage.CANCELLED, Stage.DONE, Stage.NO_DELIVERY).contains(stage)) terminal.put(order.workflowId(), stage);
                var body = JSON.toJson(new State(original, stage, List.of())).getBytes(java.nio.charset.StandardCharsets.UTF_8);
                request.sendResponseHeaders(200, body.length);
                try (var output = request.getResponseBody()) { output.write(body); }
            });
            server.start();
        }
        URI endpoint() { return URI.create("http://127.0.0.1:" + server.getAddress().getPort()); }
        public void close() { storeResponse.countDown(); server.stop(0); }
    }
    private static void await(FrontierV3TemporalBakery pilot, BooleanSupplier condition) throws Exception {
        var bindings = new FrontierV3SecurityOwners.Bindings(BOOT.worldId());
        long deadline = System.nanoTime() + java.time.Duration.ofSeconds(10).toNanos();
        do {
            pilot.advance(100, bindings, ignored -> false);
            if (condition.getAsBoolean()) return;
            Thread.sleep(10);
        } while (System.nanoTime() < deadline);
        fail("bridge publication did not enable the expected production boundary");
    }
    private static CargoDeliveryNeed collect(ProductionStationOwnerState state) {
        var port = new ShipmentEndpoint.ProductionPort(HOME, state.station(), ActorContainerItemOrder.StationPort.OUTPUT, state.station().workerStation());
        return new CargoDeliveryNeed(state.owner(), new SubjectId("delivery:output"), new CargoDeliveryNeed.Collect(port), new CargoDeliveryNeed.Material("minecraft:bread", 2));
    }
    private static boolean allowsNeed(FrontierV3TemporalBakery pilot, ProductionStationOwnerState state, CargoDeliveryNeed need) {
        var output = state.machine().operation().map(ProductionOperation::outputId).or(() -> state.supply().map(StationSupplyOrder::output)).orElse(new SubjectId("lot:fixture-output"));
        return pilot.allowsNeed(state, need, outputStock(state, Set.of(output)));
    }
    private static FungibleResourceLedger outputStock(ProductionStationOwnerState state, Set<SubjectId> outputs) {
        var lots = new HashMap<SubjectId, ResourceLot>(); var quantities = new HashMap<SubjectId, Integer>();
        for (var id : outputs) { lots.put(id, new ResourceLot(id, HOME, "minecraft:bread", 1, "fixture", List.of())); quantities.put(id, 1); }
        var custody = state.station().custody(ActorContainerItemOrder.StationPort.OUTPUT);
        var account = new CustodyAccount(ContainerResourceAccounts.id(custody), custody, quantities, Map.of());
        return new FungibleResourceLedger(lots, Map.of(), Map.of(account.id(), account), Map.of());
    }
    private static FrontierV3TemporalBakery pilot(Path path, Bridge bridge) {
        return new FrontierV3TemporalBakery(path, BOOT, () -> { }, () -> INCARNATION, HOME.value(), bridge.endpoint());
    }
    @Test void widenedScopeRestoresDispatchAndAdmitsItsSuccessorDuringTerminalReconciliation(@TempDir Path directory) throws Exception {
        try (var bridge = new Bridge()) {
            var path = directory.resolve("food.json");
            var first = station(0); var previous = order(first, "lot:dispatched");
            var initial = pilot(path, bridge);
            try { initial.submit(first, previous); } finally { initial.close(); }
            var checkpoint = JSON.fromJson(java.nio.file.Files.readString(path), com.google.gson.JsonArray.class);
            var entry = checkpoint.get(0).getAsJsonObject();
            var external = JSON.fromJson(entry.get("order"), Order.class);
            entry.add("evidence", JSON.toJsonTree(List.of(new Observation(external.workflowId(), Stage.STORE, 10, 2, "confirmed pickup"))));
            entry.addProperty("baked", 2); entry.addProperty("stored", 2);
            java.nio.file.Files.writeString(path, JSON.toJson(checkpoint));

            var widened = new FrontierV3TemporalBakery(path, BOOT, () -> { }, () -> INCARNATION, "*", bridge.endpoint());
            try {
                bridge.stages.put(previous.output().value(), Stage.STORE);
                await(widened, () -> bridge.storeSignal.getCount() == 0);
                assertFalse(widened.manages(first), "an in-flight observation must preserve the confirmed dispatch stage");
                bridge.stages.put(previous.output().value(), Stage.DONE);
                bridge.storeResponse.countDown();

                var secondHome = BOOT.settlements().get(1).id();
                var other = station(secondHome, 0, "other-bakery"); var otherOrder = order(other, "lot:other-settlement");
                var next = station(10); var successor = order(next, "lot:successor");
                assertTrue(widened.submit(other, otherOrder));
                assertTrue(widened.submit(next, successor));
                await(widened, () -> widened.prepare(other).filter(otherOrder::equals).isPresent()
                        && widened.prepare(next).filter(successor::equals).isPresent()
                        && !widened.allowsOutputLots(first.owner(), Set.of(successor.output())));
                await(widened, () -> widened.allowsAppointment(first.prepared(previous).apply(first)));
                widened.close();
                var saved = java.nio.file.Files.readString(path);
                assertFalse(saved.contains(previous.output().value()));
                assertTrue(saved.contains(successor.output().value()) && saved.contains(otherOrder.output().value()));
            } finally { widened.close(); }
        }
    }
    @Test void nextBatchStartsBeforePriorWarehouseDeliveryAndOldPublicationCannotRevokeItsGrant(@TempDir Path directory) throws Exception {
        try (var bridge = new Bridge()) {
            var pilot = pilot(directory.resolve("food.json"), bridge);
            try {
                var first = station(0); var a = order(first, "lot:first");
                assertTrue(pilot.submit(first, a));
                await(pilot, () -> pilot.prepare(first).isPresent());
                assertFalse(pilot.allowsWork(first.prepared(a).apply(first)));
                bridge.stages.put(a.output().value(), Stage.STORE);
                await(pilot, () -> !pilot.manages(first));
                var second = station(10); var b = order(second, "lot:second");
                assertTrue(pilot.submit(second, b));
                await(pilot, () -> pilot.prepare(second).filter(b::equals).isPresent());
                var supplied = second.prepared(b).apply(second);
                assertFalse(pilot.allowsWork(supplied), "prior STORE must not authorize a new SUPPLY");
                bridge.stages.put(b.output().value(), Stage.BAKE);
                await(pilot, () -> pilot.allowsWork(supplied));
                bridge.stages.put(b.output().value(), Stage.STORE);
                await(pilot, () -> allowsNeed(pilot, supplied, collect(supplied)));
                bridge.stages.put(a.output().value(), Stage.DONE);
                await(pilot, () -> pilot.allowsAppointment(first.prepared(a).apply(first)));
                assertTrue(allowsNeed(pilot, supplied, collect(supplied)), "old completion must not erase the newer dispatch grant");
                pilot.close();
                var checkpoint = java.nio.file.Files.readString(directory.resolve("food.json"));
                assertTrue(checkpoint.contains("lot:second"));
                assertFalse(checkpoint.contains("lot:first"), "completed entries must not grow the checkpoint indefinitely");
            } finally { pilot.close(); }
        }
    }
    @Test void dispatchQuantityControlsBackpressureAndIndependentIdentitiesRecover(@TempDir Path directory) throws Exception {
        try (var bridge = new Bridge()) {
            var path = directory.resolve("food.json"); var initial = pilot(path, bridge); FrontierV3TemporalBakery restored = null;
            try {
                var first = station(0); var a = order(first, "lot:old-dispatch");
                initial.submit(first, a); bridge.stages.put(a.output().value(), Stage.STORE);
                await(initial, () -> !initial.manages(first));
                var second = station(10); var b = order(second, "lot:new-dispatch");
                initial.submit(second, b); bridge.stages.put(b.output().value(), Stage.STORE);
                await(initial, () -> allowsNeed(initial, second.prepared(b).apply(second), collect(second)));
                assertFalse(initial.manages(station(20)), "two small dispatches hold four bread, not two whole buffers");
                var outputs = new HashSet<SubjectId>(Set.of(a.output(), b.output()));
                for (int index = 0; index < 3; index++) {
                    var current = station(20 + index);
                    var extra = new StationSupplyOrder(current.owner(), current.revision() + 1, BakeryRecipes.BREAD, 20,
                            Map.of("minecraft:wheat", 60), Optional.empty(), new SubjectId("lot:buffer-" + index));
                    assertTrue(initial.submit(current, extra));
                    assertTrue(initial.manages(current), "an unconfirmed producer still excludes another producing order");
                    bridge.stages.put(extra.output().value(), Stage.STORE);
                    outputs.add(extra.output());
                    await(initial, () -> initial.allowsOutputLots(first.owner(), outputs));
                }
                assertTrue(initial.manages(station(30)), "64 bread awaiting delivery fill the bounded dispatch buffer");
                initial.close();
                var checkpoint = java.nio.file.Files.readString(path);
                assertTrue(checkpoint.contains(a.output().value()) && checkpoint.contains(b.output().value()));
                restored = pilot(path, bridge);
                var recovered = restored;
                await(recovered, () -> recovered.allowsOutputLots(first.owner(), outputs));
                assertTrue(recovered.manages(station(20)));
                bridge.stages.put(a.output().value(), Stage.DONE);
                await(recovered, () -> !recovered.manages(station(20)));
                assertTrue(restored.submit(station(20), order(station(20), "lot:third")));
            } finally { initial.close(); if (restored != null) restored.close(); }
        }
    }
}
