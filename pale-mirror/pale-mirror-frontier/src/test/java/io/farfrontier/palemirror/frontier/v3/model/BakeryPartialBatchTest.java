package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.process.ProductionProcess;
import io.farfrontier.palemirror.frontier.v3.process.StrategicObjectiveProcess;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BakeryPartialBatchTest {
    @ParameterizedTest @ValueSource(booleans = {false, true})
    void independentFilteredWarehousesCompleteTheSameStationJobWithoutTheOriginalDepot(boolean replaceOutput) {
        var state = fixture(24); var home = state.bootstrap().settlements().getFirst();
        var depot = FrontierWorldState.depotId(home.id()); var original = state.inventory().containers().get(depot).storage().orElseThrow();
        // Reconfigure distinct real inventory ports; the depot's old offset is
        // already occupied by imported fabric and cannot host another chest.
        var source = emptyStore(state, home.id(), Set.of(depot));
        state = filteredStore(state, source, "minecraft:wheat", 101);
        var destination = emptyStore(state, home.id(), Set.of(depot, source));
        state = filteredStore(state, destination, "minecraft:bread", 101);
        var resources = state.inventory().fungibleResources(); var accounts = new LinkedHashMap<>(resources.accounts());
        var old = accounts.remove(ReferenceContainerCustody.scopeId(depot)); var sourceAccount = ReferenceContainerCustody.scopeId(source);
        accounts.put(sourceAccount, new CustodyAccount(sourceAccount, new ResourceCustody.Container(source), old.lotQuantities(), Map.of()));
        state = state.withInventory(state.inventory().withFungibleResources(new FungibleResourceLedger(resources.lots(), resources.claims(), accounts, resources.bindings())));
        var excluded = new ResourceStoragePolicy(original.endpoint(), new ResourceStorageFilter(false, Set.of(), Map.of()), 0, original.role());
        state = new ResourceStoragePolicyChanged(depot, original, excluded).apply(state, home.id());
        var task = state.strategicPlans().tasks().values().iterator().next(); var started = start(state, task); var job = started.job();
        assertEquals(source, StationWorkStorage.source(job)); assertEquals(destination, StationWorkStorage.destination(job));
        state = StrategicObjectiveProcess.reduceTaskTransition(state, home.id(), new StrategicTaskTransition(task.id(), StrategicTaskStatus.ACTIVE));
        state = ProductionProcess.reduceStarted(state, home.id(), started);
        assertEquals(24L, state.pendingContainerInbound(destination).quantities().get("minecraft:bread"), "remote output capacity is retained before pickup");
        var codec = new FrontierWorldStateCodec(); var seen = EnumSet.noneOf(BakeryColdStep.Action.class);
        var expectedDestination = destination; boolean replaced = false;
        for (long due = 300, steps = 0; state.productionJobs().containsKey(job.id()) && steps < 700; due += 20, steps++) {
            state = BakeryTestClock.arrive(state, job, due);
            due = BakeryTestClock.due(state, job, due);
            var current = state.productionJobs().get(job.id());
            if (replaceOutput && !replaced && current.stationWork().orElseThrow().phase() == StationWorkState.Phase.DEPOT_DELIVERY) {
                var alternate = emptyStore(state, home.id(), Set.of(depot, source, destination));
                state = filteredStore(state, alternate, "minecraft:bread", 200);
                var record = PhysicalReplicaRecord.expected(destination, ReferenceContainerCustody.semanticKind(state, destination), 1,
                        ReferenceContainerCustody.canonicalFingerprint(state, destination), ReferenceContainerCustody.provenance(destination));
                var custody = state.replicaCustody().declare(record).observe(destination, 1, 1, record.fingerprint(), record.provenance(), 1);
                var conflict = ReplicaCustodyDiagnosticProducer.conflict(destination, 1, 2, "missing", record.provenance());
                state = state.withChanges(FrontierWorldStateUpdate.begin().replicaCustody(custody.conflict(destination, 1, 2,
                        conflict.fingerprint(), conflict.provenance(), conflict.diagnostic())));
                var retarget = io.farfrontier.palemirror.frontier.v3.process.StationWorkStorageReplacement.select(state, current).orElseThrow();
                assertEquals(alternate, retarget.destinationContainer());
                var payloads = io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldPayloadCodecs.create();
                assertEquals(retarget, payloads.decode(retarget.type(), payloads.encode(retarget)));
                var before = state.inventory().fungibleResources();
                var predecessor = state;
                state = assertDoesNotThrow(() -> {
                    try (var binding = io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.bind((geometry, start, target) -> {
                        throw new AssertionError("replaying output storage replacement must not search for a route");
                    })) {
                        return io.farfrontier.palemirror.frontier.v3.process.StationWorkStorageReplacement.apply(predecessor, home.id(), retarget);
                    }
                });
                assertEquals(before, state.inventory().fungibleResources(), "endpoint replacement is not stock transfer");
                var redirected = state;
                assertThrows(IllegalArgumentException.class, () -> io.farfrontier.palemirror.frontier.v3.process.StationWorkStorageReplacement.apply(redirected, home.id(), retarget));
                state = codec.decode(codec.encode(state)); current = state.productionJobs().get(job.id());
                expectedDestination = alternate; replaced = true;
            }
            state = BakeryTestClock.arrive(state, current, due); current = state.productionJobs().get(job.id());
            var planned = ProductionProcess.planCompletion(state, ProductionProcess.complete(current, due));
            var next = planned.stream().map(ProposedEvent::payload).filter(BakeryColdStep.class::isInstance).map(BakeryColdStep.class::cast).findFirst();
            assertTrue(next.isPresent(), "phase=" + current.stationWork().orElseThrow() + ";body=" + state.actorLocations().get(current.workerId()).body()
                    + ";cause=" + io.farfrontier.palemirror.frontier.v3.process.StationWorkProcess.coldRouteBlocker(state, current) + ";planned=" + planned);
            var step = next.orElseThrow();
            state = ProductionProcess.reduceBakeryColdStep(state, home.id(), step);
            if (seen.add(step.action())) state = codec.decode(codec.encode(state));
        }
        assertFalse(state.productionJobs().containsKey(job.id()));
        assertTrue(seen.containsAll(EnumSet.of(BakeryColdStep.Action.PICKUP, BakeryColdStep.Action.LOAD, BakeryColdStep.Action.RECIPE,
                BakeryColdStep.Action.UNLOAD, BakeryColdStep.Action.DELIVER)));
        assertEquals(24, state.inventory().fungibleResources().unclaimedQuantity(ReferenceContainerCustody.scopeId(expectedDestination), home.id(), "minecraft:bread"));
        assertTrue(state.pendingContainerInbound(destination).isEmpty());
    }
    @ParameterizedTest @ValueSource(ints = {1, 60, 64, 80})
    void availableMultiLotBatchCompletesThroughStationAndRecovery(int stock) {
        var state = fixture(stock);
        var task = state.strategicPlans().tasks().values().iterator().next();
        int quantity = Math.min(64, stock);
        var started = start(state, task);
        var job = started.job();
        assertEquals(quantity, job.outputCount());
        assertEquals(quantity, job.inputQuantities().values().stream().mapToInt(Integer::intValue).sum());
        state = StrategicObjectiveProcess.reduceTaskTransition(state, task.ownerId(),
                new StrategicTaskTransition(task.id(), StrategicTaskStatus.ACTIVE));
        state = ProductionProcess.reduceStarted(state, task.ownerId(), started);
        assertEquals(stock - quantity, state.inventory().fungibleResources().unclaimedQuantity(
                job.stationWork().orElseThrow().sourceAccountId(), task.ownerId(), "minecraft:wheat"));
        var codec = new FrontierWorldStateCodec();
        EnumSet<BakeryColdStep.Action> seen = EnumSet.noneOf(BakeryColdStep.Action.class);
        for (long due = 300L, steps = 0; state.productionJobs().containsKey(job.id()) && steps < 700; due += 20L, steps++) {
            state = BakeryTestClock.arrive(state, job, due);
            due = BakeryTestClock.due(state, job, due);
            var step = ProductionProcess.planCompletion(state, ProductionProcess.complete(
                    state.productionJobs().get(job.id()), due)).stream().map(ProposedEvent::payload)
                    .filter(BakeryColdStep.class::isInstance).map(BakeryColdStep.class::cast).findFirst().orElseThrow();
            state = ProductionProcess.reduceBakeryColdStep(state, task.ownerId(), step);
            if (seen.add(step.action())) state = codec.decode(codec.encode(state));
        }
        assertFalse(state.productionJobs().containsKey(job.id()), "partial batch must deliver, not just be admitted");
        assertTrue(seen.containsAll(EnumSet.of(BakeryColdStep.Action.PICKUP, BakeryColdStep.Action.LOAD,
                BakeryColdStep.Action.RECIPE, BakeryColdStep.Action.UNLOAD, BakeryColdStep.Action.DELIVER)));
        assertEquals(quantity, state.inventory().fungibleResources().totalQuantity(task.ownerId(), "minecraft:bread"));
        assertEquals(stock - quantity, state.inventory().fungibleResources().totalQuantity(task.ownerId(), "minecraft:wheat"));
        assertTrue(state.inventory().fungibleResources().claims().isEmpty());
        assertEquals(StrategicTaskStatus.COMPLETED, state.strategicPlans().tasks().get(task.id()).status());
    }

    @Test void boundPartialStacksUseTheSameAllocationAndRejectMismatchedHandQuantity() {
        var state = fixture(60);
        var task = state.strategicPlans().tasks().values().iterator().next();
        var depot = FrontierWorldState.depotId(task.ownerId());
        var account = ReferenceContainerCustody.scopeId(depot);
        var resources = state.inventory().fungibleResources();
        var observed = List.of(
                new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ContainerSlot(
                        new InventoryCustody.ContainerSlot(depot, 3)), "minecraft:wheat", 30),
                new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ContainerSlot(
                        new InventoryCustody.ContainerSlot(depot, 8)), "minecraft:wheat", 30));
        resources = resources.rebind(account, 1L, FungiblePhysicalObservation.bind(resources, account, 1L, observed));
        state = ReferenceContainerCustodyFixtures.observedAndHeld(
                state.withInventory(state.inventory().withFungibleResources(resources)), depot);
        var started = start(state, task);
        var job = started.job();
        assertEquals(60, job.outputCount());
        assertInstanceOf(ProductionInputHold.FungibleBound.class, job.inputHold());
        state = StrategicObjectiveProcess.reduceTaskTransition(state, task.ownerId(),
                new StrategicTaskTransition(task.id(), StrategicTaskStatus.ACTIVE));
        state = ProductionProcess.reduceStarted(state, task.ownerId(), started);
        var hold = (ProductionInputHold.FungibleBound) job.inputHold();
        var order = new ActorContainerItemOrder(job.id(), job.workerId(), ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(account, new ResourceCustody.Container(depot),
                        job.stationWork().orElseThrow().actorAccountId(), new ResourceCustody.Actor(job.workerId()),
                        Optional.of(hold.claimId()), "minecraft:wheat", job.inputQuantities()),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(depot),
                StationWorkGoal.current(state, job).station(), ActorContainerItemOrder.Hand.MAIN, 1L, 1L);
        var handAddress = new PhysicalStackAddress.ActorHand(job.workerId(), UUID.fromString(
                "00000000-0000-0000-0000-000000000111"), ActorContainerItemOrder.Hand.MAIN);
        var before = state.inventory().fungibleResources();
        assertThrows(IllegalArgumentException.class, () -> before.transferActorOrderObservedStacks(order, 1L, 1L,
                List.of(), List.of(new FungiblePhysicalObservation.Stack(handAddress, "minecraft:wheat", 59))));
        var taken = before.transferActorOrderObservedStacks(order, 1L, 1L, List.of(),
                List.of(new FungiblePhysicalObservation.Stack(handAddress, "minecraft:wheat", 60)));
        assertEquals(job.inputQuantities(), taken.accounts().get(job.stationWork().orElseThrow().actorAccountId()).lotQuantities());
        assertFalse(taken.accounts().containsKey(account));
        assertEquals(state, new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(state)));
    }

    @Test void emptyInputCannotCreateABatch() {
        var state = fixture(0);
        var owner = state.bootstrap().settlements().getFirst().id();
        assertTrue(BakeryBatchSelection.available(state, owner).isEmpty());
        assertTrue(BakeryBatchSelection.admissible(state, owner, 0L).isEmpty());
        var recipe = ProductionCatalog.initial().require(BakeryRecipes.BREAD);
        assertThrows(IllegalArgumentException.class, () -> recipe.outputForInput(0));
        assertThrows(IllegalArgumentException.class, () -> recipe.outputForInput(65));
    }

    @Test void outputCapacityLimitsTheBatchWithoutConsumingAnotherOwnersReservation() {
        var state = fixture(64);
        var owner = state.bootstrap().settlements().getFirst().id();
        var depot = FrontierWorldState.depotId(owner);
        var accountId = ReferenceContainerCustody.scopeId(depot);
        var resources = state.inventory().fungibleResources();
        var pantry = CommunalDiningPlan.initialFoodStorage(state.bootstrap(), owner);
        var destinationAccount = ReferenceContainerCustody.scopeId(pantry);
        var bread = new SubjectId("lot:partial-capacity-bread");
        var lots = new LinkedHashMap<>(resources.lots());
        lots.put(bread, new ResourceLot(bread, owner, "minecraft:bread", 60, "test:stock", List.of()));
        var quantities = Map.of(bread, 60);
        var accounts = new LinkedHashMap<>(resources.accounts());
        accounts.put(destinationAccount, new CustodyAccount(destinationAccount, new ResourceCustody.Container(pantry), quantities, Map.of()));
        resources = new FungibleResourceLedger(lots, resources.claims(), accounts, resources.bindings());
        var claim = new ClaimAllocation(new SubjectId("claim:external-wheat"), new SubjectId("work:external"),
                owner, "minecraft:wheat", 4, Map.of(), ClaimPurpose.EXTERNAL_RESERVATION);
        resources = resources.reserve(claim, accountId);
        var inventory = state.inventory().withFungibleResources(resources);
        while (inventory.firstFreeSlot(pantry).isPresent()) {
            int slot = inventory.firstFreeSlot(pantry).orElseThrow();
            inventory = inventory.store(new ExactItemStack(new SubjectId("item:partial-capacity-" + slot), owner,
                    "minecraft:stone", 1, new InventoryCustody.ContainerSlot(pantry, slot)));
        }
        state = state.withInventory(inventory);
        // Capacity is tested for one eligible receiver. Other current imported
        // stores must not silently provide additional output room in this fixture.
        for (var record : state.inventory().containers().values().stream().toList()) {
            if (!record.ownerId().equals(owner) || record.id().equals(pantry) || record.storage().isEmpty()) continue;
            var policy = record.storage().orElseThrow();
            if (!policy.filter().accepts("minecraft:bread")) continue;
            state = new ResourceStoragePolicyChanged(record.id(), policy,
                    new ResourceStoragePolicy(policy.endpoint(), policy.filter().excluding(Set.of("minecraft:bread")),
                            policy.priority(), policy.role())).apply(state, owner);
        }
        assertEquals(60, BakeryBatchSelection.available(state, owner).orElseThrow().quantity());
        assertEquals(4, BakeryBatchSelection.admissible(state, owner, 0L).orElseThrow().quantity(),
                "only four bread fit; the other owner's wheat cannot free the input slot");
        assertEquals(resources.claims(), state.inventory().fungibleResources().claims(), "selection is read-only");
    }

    private static SubjectId emptyStore(FrontierWorldState state, SubjectId owner, Set<SubjectId> excluded) {
        var kitchen = FrontierWorldStateSupport.settlement(state.bootstrap(), owner).structures().stream()
                .filter(building -> building.kind() == StructureKind.KITCHEN).findFirst().orElseThrow();
        return state.inventory().containers().values().stream()
                .filter(record -> record.ownerId().equals(owner) && !excluded.contains(record.id()))
                .filter(record -> record.storage().map(ResourceStoragePolicy::endpoint)
                        .filter(endpoint -> endpoint instanceof ShipmentEndpoint.Storage storage
                                && storage.facilityId().filter(kitchen.id()::equals).isPresent()).isPresent())
                .filter(record -> record.storage().isPresent() && record.productionStation().isEmpty())
                .filter(record -> state.inventory().items().values().stream().noneMatch(item ->
                        item.custody() instanceof InventoryCustody.ContainerSlot slot && slot.containerId().equals(record.id())))
                .filter(record -> FungibleResourceCustodySupport.accountAtContainer(state, record.id())
                        .map(account -> account.lotQuantities().isEmpty() && account.claimQuantities().isEmpty()).orElse(true))
                .sorted(Comparator.comparing(ContainerRecord::id)).map(ContainerRecord::id).findFirst().orElseThrow();
    }

    private static FrontierWorldState filteredStore(FrontierWorldState state, SubjectId id, String item, int priority) {
        var record = state.inventory().containers().get(id);
        var policy = record.storage().orElseThrow();
        return new ResourceStoragePolicyChanged(id, policy, new ResourceStoragePolicy(policy.endpoint(),
                new ResourceStorageFilter(false, Set.of(item), Map.of()), priority, ResourceStorageRole.WAREHOUSE))
                .apply(state, record.ownerId());
    }

    private static ProductionStarted start(FrontierWorldState state, StrategicTask task) {
        return ProductionProcess.planStart(state, ProductionProcess.start(task, 200L)).stream().map(ProposedEvent::payload)
                .filter(ProductionStarted.class::isInstance).map(ProductionStarted.class::cast).findFirst().orElseThrow();
    }

    static FrontierWorldState fixture(int stock) {
        return fixture(stock, FrontierRulesets.production());
    }
    static FrontierWorldState fixture(int stock, FrontierRuleset rules) {
        var state = ProductionProcessFixture.productionTask(FrontierWorldState.initial(FrontierBootstrapper.create(
                new WorldId("frontier:partial-bakery"), 41L, rules)), StrategicTaskStatus.PENDING);
        var owner = state.bootstrap().settlements().getFirst().id();
        var depot = FrontierWorldState.depotId(owner);
        var accountId = ReferenceContainerCustody.scopeId(depot);
        var prior = state.inventory().fungibleResources();
        var lots = new LinkedHashMap<>(prior.lots());
        var accounts = new LinkedHashMap<>(prior.accounts());
        var account = accounts.remove(accountId);
        account.lotQuantities().keySet().forEach(lots::remove);
        var quantities = new LinkedHashMap<SubjectId, Integer>();
        for (int remaining = stock, part = 0; remaining > 0; part++) {
            int count = Math.min(30, remaining);
            var id = new SubjectId("lot:partial-wheat-" + part);
            lots.put(id, new ResourceLot(id, owner, "minecraft:wheat", count, "test:partial-stock", List.of()));
            quantities.put(id, count); remaining -= count;
        }
        if (stock > 0) accounts.put(accountId, new CustodyAccount(accountId,
                new ResourceCustody.Container(depot), quantities, Map.of()));
        return state.withInventory(state.inventory().withFungibleResources(
                new FungibleResourceLedger(lots, prior.claims(), accounts, prior.bindings())));
    }
}
