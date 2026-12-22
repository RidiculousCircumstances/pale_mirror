package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.LocalHaul;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3LogisticsPlanningDemandTest {
    @Test void aLargeWorkerSampleCannotEraseTheDecisionOrThePickupLimit() {
        var facts = new LinkedHashMap<String, Object>();
        facts.put("courierJob", "work:courier-1");
        facts.put("allocationLimit", 3);
        facts.put("workerPoolSize", 7);
        facts.put("workerPool", List.of("worker"));
        assertEquals(facts, FrontierV3OwnedLogisticsPlanning.boundedObservation(facts));
        int overhead = new com.google.gson.Gson().toJson(facts).length() - "worker".length();
        facts.put("workerPool", List.of("x".repeat(4084 - overhead)));
        assertEquals(facts, FrontierV3OwnedLogisticsPlanning.boundedObservation(facts));
        assertEquals(Map.of("courierJob", "work:courier-1", "allocationLimit", 3, "workerPoolSize", 7,
                "economyRevision", 60487L, "omittedSamples", List.of("workerPool")),
                FrontierV3OwnedLogisticsPlanning.preparationObservation(facts, 60487));
        facts.put("workerPool", List.of("x".repeat(4242)));
        var observed = FrontierV3OwnedLogisticsPlanning.boundedObservation(facts);
        assertEquals(Map.of("courierJob", "work:courier-1", "allocationLimit", 3, "workerPoolSize", 7,
                "omittedSamples", List.of("workerPool")), observed);
    }
    @Test void aReplacementOrderCannotInheritTheOldTripButAPartialTripAndItsCleanupRetainTheirCause() {
        var base = need(20);
        var before = new DeliveryObligation(new OwnerIntentReference(base.requester(), new SubjectId("item:same-repaired-hoe"), 7),
                DeliveryObligation.Role.INPUT, "minecraft:wheat", 20);
        var later = new DeliveryObligation(new OwnerIntentReference(base.requester(), before.consumer().subject(), 8), before.role(), before.item(), 20);
        var planned = base.forObligation(before); var current = base.forObligation(later);
        var offered = offer(10).forObligation(Optional.of(before));
        assertTrue(FrontierV3OwnedLogisticsPlanning.forCurrentNeed(planned, current, offered).isEmpty(),
                "same item, request and port are insufficient when its consuming order changed");
        assertSame(offered, FrontierV3OwnedLogisticsPlanning.forCurrentNeed(planned, planned, offered).orElseThrow());
        var carried = offered.advance(LogisticsJob.Phase.TO_DESTINATION);
        var remaining = planned.remainingAfter(List.of(carried)).orElseThrow();
        assertEquals(10, ((CargoDeliveryNeed.Material) remaining.payload()).quantity());
        assertEquals(before.consumer(), remaining.obligation().orElseThrow().consumer());
        assertEquals(20, ((CargoDeliveryNeed.Material) current.remainingAfter(List.of(carried)).orElseThrow().payload()).quantity(),
                "old cargo is not a confirmed contribution to the new order");
        var access = new ResourceStockChange.Borrow(owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME.value()),
                new OwnerOperationId(offered.admission().operation().producer(), OwnerOperationId.Kind.RESOURCE_BORROW, 1),
                offered.admission().operation().producer(), offered.grant()).forObligation(offered.obligation());
        var state = LogisticsOwnerState.fresh(offered.admission().operation().producer(), List.of(ACTOR)).changed(carried, Optional.of(access));
        var recovered = io.farfrontier.palemirror.frontier.v3.persistence.LogisticsOwnerCodec.snapshot(
                io.farfrontier.palemirror.frontier.v3.persistence.LogisticsOwnerCodec.snapshot(state));
        assertEquals(Optional.of(before), recovered.jobs().get(ACTOR).advance(LogisticsJob.Phase.CLEARING).obligation());
        assertEquals(Optional.of(before), LogisticsOwnerState.access(recovered.stock().orElseThrow()).obligation());
    }
    @Test void aDatedBufferDoesNotRequireEveryTripAtTheFirstUsefulDeadline() {
        var base = need(63);
        var milestones = new ArrayList<CargoDeliveryNeed.Milestone>();
        for (int portion = 1; portion <= 21; portion++) milestones.add(new CargoDeliveryNeed.Milestone(portion * 3, 200 + (portion - 1) * 1000));
        var dated = new CargoDeliveryNeed(base.requester(), base.id(), base.route(), new CargoDeliveryNeed.Material("minecraft:wheat", 63, 3), true)
                .scheduled(new CargoDeliveryNeed.Timing("batch:finite", milestones));
        var work = DeliveryWorkload.requests(dated, 100, 21, 3, 0, 320);
        assertEquals(2, DeliveryWorkload.target(List.of(1000L), work, 64),
                "one added courier can serve the first portion; the retained courier later helps replenish the buffer");
        var remainder = dated.remainingAfter(List.of(offer(3).advance(LogisticsJob.Phase.TO_DESTINATION))).orElseThrow();
        assertEquals(1200, remainder.timing().orElseThrow().usefulByTick());
        assertEquals(2200, remainder.timing().orElseThrow().byTick(6), "the third portion retains its own date after covering the first");
        assertEquals(1, DeliveryWorkload.target(List.of(1000L), DeliveryWorkload.requests(remainder, 100, 20, 3, 0, 320), 64),
                "a confirmed first manifest must not hire another worker for that same urgent portion");
    }
    @Test void batchingPreservesTheUsefulDateAndAChangedDatePreservesPreparedWork() {
        assertFalse(DeliveryBatching.keepsUsefulDeadline(3, 3, 100, 160, 120));
        assertFalse(DeliveryBatching.keepsUsefulDeadline(3, 3, 100, 160, -10));
        assertTrue(DeliveryBatching.keepsUsefulDeadline(3, 3, 100, 160, 200));
        assertTrue(DeliveryBatching.keepsUsefulDeadline(1, 3, 100, 160, 120), "the first stop alone cannot release this consumer");
        var planned = need(3).scheduled(new CargoDeliveryNeed.Timing("batch:one", List.of(new CargoDeliveryNeed.Milestone(3, 100))));
        var current = need(3).scheduled(new CargoDeliveryNeed.Timing("batch:one", List.of(new CargoDeliveryNeed.Milestone(3, 80))));
        var ready = offer(3);
        assertSame(ready, FrontierV3OwnedLogisticsPlanning.forCurrentNeed(planned, current, ready).orElseThrow(),
                "deadline refinement cannot discard a valid prepared route and manifest");
    }
    @Test void supplyOffersIncludeActualFinishedOutputButNeverAnotherStationsInput() {
        var boot = FrontierBootstrapper.create(new WorldId("test:direct-station-supply"), 140,
                FrontierRulesets.installed("frontier-v3-clinical-care-r35"));
        var geometry = FrontierWorldState.initial(boot);
        var home = boot.settlements().getFirst();
        var seed = FrontierV3InitialResources.from(boot, geometry.inventory()).stock().stream()
                .filter(value -> value.settlement().equals(home.id())).findFirst().orElseThrow();
        var source = seed.sources().stream().filter(value -> value.container().productionStation().isPresent()).findFirst().orElseThrow();
        var spec = source.container().productionStation().orElseThrow();
        var output = spec.custody(ActorContainerItemOrder.StationPort.OUTPUT);
        var input = spec.custody(ActorContainerItemOrder.StationPort.INPUT);
        var finished = new ResourceLot(new SubjectId("lot:finished"), home.id(), "minecraft:oak_planks", 8, "actual-output", List.of());
        var privateInput = new ResourceLot(new SubjectId("lot:private-input"), home.id(), "minecraft:oak_planks", 7, "actual-input", List.of());
        var ledger = seed.resources().issue(finished, new CustodyAccount(ContainerResourceAccounts.id(output), output, Map.of(finished.id(), 8), Map.of()))
                .issue(privateInput, new CustodyAccount(ContainerResourceAccounts.id(input), input, Map.of(privateInput.id(), 7), Map.of()));
        var stock = new ResourceStockGenesis(home.id(), ledger, seed.sources(), seed.mobile(), seed.personal()).initial(boot.worldId());
        var sources = seed.sources().stream().collect(java.util.stream.Collectors.toMap(value -> value.container().id(), value -> value));
        var owner = LogisticsOwnerState.fresh(new CanonicalOwnerId(boot.worldId(), CanonicalOwnerId.Kind.LOGISTICS, home.id()), List.of(home.residents().getFirst().id()));
        var captured = new FrontierV3OwnedLogisticsPlanning.Input(geometry, owner, stock, sources, List.of(), List.of(), List.of());
        var options = FrontierV3OwnedLogisticsPlanning.supplySources(captured, "minecraft:oak_planks");
        var direct = options.stream().filter(value -> value.accountId().equals(ContainerResourceAccounts.id(output))).findFirst().orElseThrow();
        assertEquals(8, direct.quantity());
        assertEquals(ActorContainerItemOrder.StationPort.OUTPUT, ((ShipmentEndpoint.ProductionPort) direct.endpoint()).port());
        assertTrue(options.stream().noneMatch(value -> value.accountId().equals(ContainerResourceAccounts.id(input))));
    }

    @org.junit.jupiter.api.Test
    void aNearbyCrumbDoesNotBeatAUsefulLoadButAFullStackCannotJustifyAnyDetour() {
        assertTrue(FrontierV3OwnedLogisticsPlanning.comparePickupEffort(86, 2, 160, 63) > 0,
                "the observed two-grain trip must not outrank a useful larger delivery");
        assertTrue(FrontierV3OwnedLogisticsPlanning.comparePickupEffort(10, 2, 1_000, 63) < 0,
                "quantity alone must not force a disproportionate detour");
        assertTrue(FrontierV3OwnedLogisticsPlanning.comparePickupEffort(12, 3, 60, 3) < 0,
                "both offers are capped by today's three-unit need before ranking");
    }

    @org.junit.jupiter.api.Test
    void pickupRankingKeepsFractionPrecisionAndRejectsAnEmptyInventedLoad() {
        assertTrue(FrontierV3OwnedLogisticsPlanning.comparePickupEffort(10, 3, 11, 3) < 0);
        assertEquals(0, FrontierV3OwnedLogisticsPlanning.comparePickupEffort(12, 3, 20, 5));
        assertTrue(FrontierV3OwnedLogisticsPlanning.comparePickupEffort(0, 2, 0, 1) < 0);
        assertThrows(IllegalArgumentException.class, () -> FrontierV3OwnedLogisticsPlanning.comparePickupEffort(10, 0, 20, 3));
    }
    @Test void anotherDeliveryMayReduceDemandWithoutDiscardingAStillUsefulOfferOrOverfillingIt() {
        var planned = need(63); var current = need(53); var small = offer(10);
        assertSame(small, FrontierV3OwnedLogisticsPlanning.forCurrentNeed(planned, current, small).orElseThrow());
        var original = offer(63);
        var reduced = FrontierV3OwnedLogisticsPlanning.forCurrentNeed(planned, current, original).orElseThrow();
        var before = ((LogisticsJob.Materials) original.cargo()).trip(); var after = ((LogisticsJob.Materials) reduced.cargo()).trip();
        var take = (ActorContainerItemOrder.Portion.Fungible) after.take().portion(); var place = (ActorContainerItemOrder.Portion.Fungible) after.place().portion();
        assertEquals(53, take.lotQuantities().values().stream().mapToInt(Integer::intValue).sum());
        assertEquals(take.lotQuantities(), place.lotQuantities());
        var old = ((ActorContainerItemOrder.Portion.Fungible) before.take().portion()).lotQuantities();
        take.lotQuantities().forEach((lot, count) -> assertTrue(count <= old.get(lot)));
        assertEquals(63, old.values().stream().mapToInt(Integer::intValue).sum());
        assertEquals(original.admission(), reduced.admission()); assertEquals(original.request(), reduced.request());
        assertEquals(LogisticsJob.Phase.ADMITTING, reduced.phase());
        assertSame(small, FrontierV3OwnedLogisticsPlanning.forCurrentNeed(need(10), need(64), small).orElseThrow());
    }
    @Test void aDifferentRequestPortPayloadOrExactItemCannotInheritThePreparedOffer() {
        var planned = need(63); var offered = offer(10);
        var endpoint = ((CargoDeliveryNeed.Supply) planned.route()).receiving();
        for (var replacement : List.of(
                new CargoDeliveryNeed(planned.requester(), new SubjectId("delivery:replacement"), planned.route(), planned.payload()),
                new CargoDeliveryNeed(owner(CanonicalOwnerId.Kind.PRODUCTION_STATION, "station:other"), planned.id(), planned.route(), planned.payload()),
                new CargoDeliveryNeed(planned.requester(), planned.id(), new CargoDeliveryNeed.Supply(endpoint.withStation(TO.offset(1, 0, 0))), planned.payload()),
                new CargoDeliveryNeed(planned.requester(), planned.id(), planned.route(), new CargoDeliveryNeed.Material("minecraft:stone", 10))))
            assertTrue(FrontierV3OwnedLogisticsPlanning.forCurrentNeed(planned, replacement, offered).isEmpty());
        var exact = owner(CanonicalOwnerId.Kind.EXACT_CUSTODY, "item:hoe");
        var exactNeed = new CargoDeliveryNeed(planned.requester(), planned.id(), planned.route(), new CargoDeliveryNeed.Equipment(exact));
        var pickup = new ShipmentEndpoint.Storage(HOME, SOURCE, FROM, Optional.empty(), FROM);
        var exactOffer = offered.cargo(new LogisticsJob.Equipment(exact, pickup, endpoint, Optional.empty(), Optional.empty()), LogisticsJob.Phase.ADMITTING);
        assertSame(exactOffer, FrontierV3OwnedLogisticsPlanning.forCurrentNeed(exactNeed, exactNeed, exactOffer).orElseThrow());
        var another = new CargoDeliveryNeed(planned.requester(), planned.id(), planned.route(), new CargoDeliveryNeed.Equipment(owner(CanonicalOwnerId.Kind.EXACT_CUSTODY, "item:other")));
        assertTrue(FrontierV3OwnedLogisticsPlanning.forCurrentNeed(exactNeed, another, exactOffer).isEmpty());
    }
    @Test void aRequestRolloverAccountsForTheActualManifestInsteadOfBlockingTheWholePort() {
        var before = need(6); var original = offer(3); var trip = ((LogisticsJob.Materials) original.cargo()).trip();
        var spec = new ProductionStationSpec(new SubjectId("station:bakery"), new SubjectId("facility:bakery"), DESTINATION, ProductionEquipment.BENCH,
                ProductionStationSpec.Capability.BAKING, new ProductionStationSpec.WorkplaceId("bakery"), TO, TO.offset(0, 0, 1), FacilityFacing.NORTH, 0, 1, 2);
        var receiving = new ShipmentEndpoint.ProductionPort(HOME, spec, ActorContainerItemOrder.StationPort.INPUT, TO);
        var destination = receiving.custody();
        var prior = (ActorContainerItemOrder.Portion.Fungible) trip.place().portion();
        var portion = new ActorContainerItemOrder.Portion.Fungible(prior.sourceAccountId(), prior.sourceCustody(), ContainerResourceAccounts.id(destination),
                destination, prior.claimId(), prior.itemKind(), prior.lotQuantities());
        var place = new ActorContainerItemOrder(trip.place().ownerId(), ACTOR, ActorContainerItemOrder.Direction.PLACE, portion,
                new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(spec, ActorContainerItemOrder.StationPort.INPUT), TO,
                trip.place().actorSlot(), trip.place().goalOrdinal(), trip.place().goalRevision());
        var delivery = original.cargo(new LogisticsJob.Materials(new CargoTrip(trip.take(), place)), LogisticsJob.Phase.ADMITTING);
        var next = new CargoDeliveryNeed(before.requester(), new SubjectId("delivery:successor"),
                new CargoDeliveryNeed.Supply(new ShipmentEndpoint.ProductionPort(HOME, spec, ActorContainerItemOrder.StationPort.INPUT, TO.offset(1, 0, 0))), before.payload());
        var remaining = next.remainingAfter(List.of(delivery)).orElseThrow();
        assertEquals(3, ((CargoDeliveryNeed.Material) remaining.payload()).quantity(), "the other approach still addresses the same INPUT custody, with three of six committed");
        assertFalse(remaining.acceptsPart(delivery), "an old prepared request cannot inherit the successor identity");
        var successor = new LogisticsJob(delivery.admission(), next.requester(), next.id(), delivery.cargo(), delivery.phase(), delivery.returnTo(), delivery.release(), delivery.transition());
        assertTrue(remaining.acceptsPart(successor), "a fresh three-item manifest fits the remaining deficit");
        assertTrue(new CargoDeliveryNeed(next.requester(), next.id(), next.route(), new CargoDeliveryNeed.Material("minecraft:wheat", 3))
                .remainingAfter(List.of(delivery)).isEmpty(), "rollover cannot reissue the quantity already in transit");
        assertEquals(6, ((CargoDeliveryNeed.Material) next.remainingAfter(List.of(delivery.advance(LogisticsJob.Phase.CLEARING))).orElseThrow().payload()).quantity());
        assertTrue(delivery.pendingDestination(before.requester(), destination, "minecraft:wheat"));
        assertFalse(delivery.advance(LogisticsJob.Phase.CLEARING).pendingDestination(before.requester(), destination, "minecraft:wheat"));
        assertFalse(delivery.pendingDestination(before.requester(), destination, "minecraft:coal"));
        var collection = new CargoDeliveryNeed(before.requester(), new SubjectId("delivery:collect-output"),
                new CargoDeliveryNeed.Collect(new ShipmentEndpoint.Storage(HOME, SOURCE, FROM, Optional.empty(), FROM)), before.payload());
        assertEquals(6, ((CargoDeliveryNeed.Material) collection.remainingAfter(List.of(original)).orElseThrow().payload()).quantity(),
                "incoming warehouse cargo does not reduce an independent producer collection");
        var batch = new SubjectId("lot:current-batch");
        var input = (ResourceCustody.Container) destination;
        var step = new SettlementProductionPlan.Step(batch, before.requester(), BakeryRecipes.BREAD, SettlementProductionPlan.Phase.WORK,
                input, Optional.empty(), Map.of(), Optional.empty(), Map.of(), Optional.empty(), 0, 0, Map.of());
        var plan = new SettlementProductionPlan(owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, HOME.value()), 1,
                Set.of(), Set.of("minecraft:wheat"), List.of(step), Map.of(), List.of(),
                new io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPlanner.Plan(Map.of()), Map.of(), List.of());
        var allocations = new ResourceAllocationState(Optional.of(plan), Map.of(), Map.of(), Set.of());
        var oldCargo = delivery.allocated(new EconomicResourceUse(new SubjectId("lot:retired-batch"), before.requester(), input, "minecraft:wheat"))
                .advance(LogisticsJob.Phase.TO_DESTINATION);
        var currentCargo = delivery.allocated(new EconomicResourceUse(batch, before.requester(), input, "minecraft:wheat"))
                .advance(LogisticsJob.Phase.TO_DESTINATION);
        assertEquals(6, ((CargoDeliveryNeed.Material) next.remainingAfter(List.of(oldCargo), allocations).orElseThrow().payload()).quantity());
        assertEquals(3, ((CargoDeliveryNeed.Material) next.remainingAfter(List.of(currentCargo), allocations).orElseThrow().payload()).quantity());
    }
    @Test void aCoveredManifestAndASettlingTripDoNotHideTheNextUncoveredDeliveryFromStaffing() {
        var hauling = offer(3).advance(LogisticsJob.Phase.TO_DESTINATION);
        var covered = need(3);
        var fuel = new CargoDeliveryNeed(covered.requester(), new SubjectId("delivery:urgent-fuel"), covered.route(),
                new CargoDeliveryNeed.Material("minecraft:coal", 2), true);
        var requests = FrontierV3ResidentStaffing.uncoveredDeliveries(List.of(covered, fuel), List.of(hauling), ResourceAllocationState.fresh());
        assertEquals(Set.of(FrontierV3OwnedLogisticsPlanning.RequestOrder.of(fuel)), requests);
        assertEquals(2, DeliveryWorkload.target(List.of(20L, 10L), List.of(new DeliveryWorkload.Request(100, 1000)), 64),
                "the retained couriers can serve this next request after clearing, without withdrawing another farmer");
        assertEquals(3, DeliveryWorkload.target(List.of(2000L, 2000L), List.of(new DeliveryWorkload.Request(100, 1000)), 64),
                "an urgent request still needs capacity when both couriers remain occupied beyond its deadline");
        assertEquals(2, DeliveryWorkload.target(List.of(2000L, 2000L), List.of(new DeliveryWorkload.Request(100, 1000)), 2));
    }
    @Test void urgencyRefreshRetainsUsefulSecondStopAndOnlyShrinksUnadmittedCargo() {
        var first = offer(1); var trip = ((LogisticsJob.Materials)first.cargo()).trip();
        var old = (ActorContainerItemOrder.Portion.Fungible)trip.take().portion();
        var secondStore = new ResourceCustody.Container(new SubjectId("container:second-buffer"));
        var extra = new ActorContainerItemOrder(trip.take().ownerId(), trip.take().actorId(), trip.take().direction(),
                new ActorContainerItemOrder.Portion.Fungible(ContainerResourceAccounts.id(secondStore), secondStore,
                        old.destinationAccountId(), old.destinationCustody(), Optional.empty(), old.itemKind(), Map.of(new SubjectId("lot:extra"), 4)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(secondStore.containerId()), TO, trip.take().actorSlot(), 3, 1);
        var grouped = first.cargo(new LogisticsJob.Materials(trip.addPickup(extra)), first.phase());
        var urgent = new CargoDeliveryNeed(need(3).requester(), need(3).id(), need(3).route(), new CargoDeliveryNeed.Material("minecraft:wheat", 3), true);
        var kept = FrontierV3OwnedLogisticsPlanning.forCurrentNeed(need(5), urgent, grouped).orElseThrow();
        var cargo = ((LogisticsJob.Materials)kept.cargo()).trip();
        assertTrue(cargo.following().isPresent(), "urgency must not discard the two units that complete this batch");
        assertEquals(1, cargo.take().portion().quantity());
        assertEquals(2, cargo.following().orElseThrow().portion().quantity());
        assertEquals(3, cargo.place().portion().quantity());
        var buffered = new CargoDeliveryNeed(urgent.requester(), urgent.id(), urgent.route(), new CargoDeliveryNeed.Material("minecraft:wheat", 9, 3), true);
        var covered = buffered.remainingAfter(List.of(offer(3).advance(LogisticsJob.Phase.TO_DESTINATION))).orElseThrow();
        assertEquals(6, ((CargoDeliveryNeed.Material)covered.payload()).quantity());
        assertFalse(covered.unblocksWork(), "an in-flight complete first batch leaves routine buffer work");
    }
    @Test void routineBacklogCannotHideAnUrgentVacancyOrForceAnotherFarmerForASoonFreeCourier() {
        assertEquals(2, DeliveryWorkload.target(List.of(1000L), List.of(new DeliveryWorkload.Request(100, 200),
                new DeliveryWorkload.Request(100, 12000)), 64));
        assertEquals(1, DeliveryWorkload.target(List.of(20L), List.of(new DeliveryWorkload.Request(100, 200),
                new DeliveryWorkload.Request(100, 12000)), 64));
        assertTrue(DeliveryBatching.worthwhile(1, 3, 3, 100, 160), "combine a batch faster than three one-unit trips");
        assertFalse(DeliveryBatching.worthwhile(3, 4, 3, 100, 180), "do not hold a ready first batch for an expensive crumb");
    }
    @Test void endpointFilteringProgressesWhenThePreparationPrefixHasSpentItsHostGrant() throws Exception {
        var bootstrap = FrontierBootstrapper.create(new WorldId("test:logistics-contact-progress"), 140);
        var state = FrontierWorldState.initial(bootstrap);
        var source = FrontierV3InitialResources.from(bootstrap, state.inventory()).stock().stream().flatMap(seed -> seed.sources().stream())
                .filter(value -> value.container().storage().isPresent()).findFirst().orElseThrow();
        var container = source.container();
        var endpoint = container.storage().orElseThrow().endpoint();
        var home = container.ownerId();
        var owner = LogisticsOwnerState.fresh(new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.LOGISTICS, home), Set.of(ACTOR));
        var stock = new ResourceStockGenesis(home, FungibleResourceLedger.empty(), List.of()).initial(bootstrap.worldId());
        // No receiving warehouse: after checking the actual source contacts,
        // the real calculation must conclusively exhaust, without any route or stock grant.
        var request = new CargoDeliveryNeed(owner.owner(), new SubjectId("delivery:contact-progress"),
                new CargoDeliveryNeed.Collect(endpoint), new CargoDeliveryNeed.Material("minecraft:stick", 1));
        var withdrawalOnly = ContainerRecord.storage(container.id(), home, 27, StorageBlockKind.BARREL,
                new ResourceStoragePolicy(endpoint, ResourceStorageFilter.all().excluding(Set.of("minecraft:stick")), 0, ResourceStorageRole.WAREHOUSE));
        var input = new FrontierV3OwnedLogisticsPlanning.Input(state, owner, stock,
                Map.of(container.id(), new ResourceStockGenesis.Source(withdrawalOnly, source.surface(), source.custody())), List.of(), List.of(), List.of(request));
        var host = new FrontierV3OwnedLogisticsPlanning(() -> {}, () -> {}, event -> {});
        var needType = Arrays.stream(FrontierV3OwnedLogisticsPlanning.class.getDeclaredClasses()).filter(type -> type.getSimpleName().equals("Need")).findFirst().orElseThrow();
        var needConstructor = needType.getDeclaredConstructor(CargoDeliveryNeed.class, io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.class);
        needConstructor.setAccessible(true);
        var need = needConstructor.newInstance(request, io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER);
        var planningType = Arrays.stream(FrontierV3OwnedLogisticsPlanning.class.getDeclaredClasses()).filter(type -> type.getSimpleName().equals("Planning")).findFirst().orElseThrow();
        var constructor = planningType.getDeclaredConstructor(FrontierV3OwnedLogisticsPlanning.class, FrontierV3OwnedLogisticsPlanning.Input.class, needType);
        constructor.setAccessible(true); var cursor = constructor.newInstance(host, input, need);
        var advance = planningType.getDeclaredMethod("advance"); advance.setAccessible(true);
        int contacts = StorageInteractionStations.potential(state.inventory().surfaces().get(container.id()).position(), endpoint.station()).size();
        assertTrue(contacts > 0, "exercise actual contact filtering, not an absent endpoint");
        boolean exhausted = false;
        for (int turn = 0; turn < contacts + 5 && !exhausted; turn++) {
            // A renewed portion guarantees one actual checkpoint even when its
            // immutable-input prefix has consumed the host's CPU lease.
            try (var grant = io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.bind(() -> false)) {
                exhausted = ((Optional<?>) advance.invoke(cursor)).isPresent();
            }
        }
        assertTrue(exhausted, "nested wrapper checkpoints must not consume the only progress opportunity before inspecting a contact");
        assertTrue(owner.jobs().isEmpty()); assertTrue(stock.resources().lots().isEmpty());
    }
    @Test void aReadyPairReachesRouteSelectionBeforeLaterWarehousesDespiteRemotePublications() throws Exception {
        var bootstrap = FrontierBootstrapper.create(new WorldId("test:logistics-catalog-stream"), 140);
        var initial = FrontierWorldState.initial(bootstrap);
        var seed = FrontierV3InitialResources.from(bootstrap, initial.inventory()).stock().stream()
                .filter(value -> value.sources().stream().filter(source -> source.container().storage().isPresent()).count() > 1)
                .filter(value -> value.resources().lots().values().stream().anyMatch(lot -> lot.itemKind().equals("minecraft:wheat"))).findFirst().orElseThrow();
        var stock = seed.initial(bootstrap.worldId());
        var source = seed.sources().stream().filter(value -> value.container().storage().isPresent())
                .filter(value -> FungibleResourceCustodySupport.accountsAt(stock.resources(), value.container().storage().orElseThrow().endpoint().custody()).stream()
                        .anyMatch(account -> stock.resources().unclaimedQuantity(account.id(), seed.settlement(), "minecraft:wheat") > 0)).findFirst().orElseThrow();
        var other = seed.sources().stream().filter(value -> value.container().storage().isPresent() && !value.container().id().equals(source.container().id())).findFirst().orElseThrow();
        var stores = Map.of(source.container().id(), source, other.container().id(), other);
        var owner = LogisticsOwnerState.fresh(new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.LOGISTICS, seed.settlement()), Set.of(ACTOR));
        var request = new CargoDeliveryNeed(owner.owner(), new SubjectId("delivery:stream"),
                new CargoDeliveryNeed.Collect(source.container().storage().orElseThrow().endpoint()), new CargoDeliveryNeed.Material("minecraft:wheat", 1));
        var basis = new FrontierV3OwnedLogisticsPlanning.Input(initial, owner, stock, stores, List.of(), List.of(), List.of(request));
        var cursor = planningCursor(basis, request);
        var latest = cursor.getClass().getDeclaredField("latest"); latest.setAccessible(true);
        var receiverIndex = cursor.getClass().getDeclaredField("receiverIndex"); receiverIndex.setAccessible(true);
        var receivers = cursor.getClass().getDeclaredField("receivers"); receivers.setAccessible(true);
        var demands = new HashSet<List<SurfaceAnchor>>(); boolean earlyQuery = false;
        var routes = recordingRoutes(demands, new PedestrianRouteResult(
                PedestrianRouteResult.Status.PLANNING, List.of(), 0, 0, "pending"));
        int sourceContacts = StorageInteractionStations.potential(source.surface().position()).size();
        // One source and the first receiver may be filtered one contact per
        // grant. Later receivers cannot be a prerequisite for the first query.
        int portions = sourceContacts * (stores.size() + 1) * 4 + 32;
        for (int turn = 0; turn < portions && demands.size() <= stores.size(); turn++) {
            var remote = initial.bootstrap().settlements().stream().filter(value -> !value.id().equals(seed.settlement()))
                    .findFirst().orElseThrow().structures().getFirst().anchor();
            var published = initial.recordPhysicalDelta(new PhysicalDelta(remote, PhysicalDeltaKind.UNKNOWN_SCAR,
                    Optional.empty(), Optional.empty(), "test:remote-" + turn));
            latest.set(cursor, new FrontierV3OwnedLogisticsPlanning.Input(published, owner, stock, stores, List.of(), List.of(), List.of(request)));
            try (var grant = io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget.bind(() -> false)) {
                var prepared = io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRoutePlanning.prepareCursor(routes,
                        io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianCalculationMemory.empty(), () -> advanceCursor(cursor));
                assertFalse(prepared.observation().awaitsDependency(), "an acquired route cannot park independent catalog work");
            }
            if (!demands.isEmpty() && !earlyQuery) {
                assertTrue(receiverIndex.getInt(cursor) < ((List<?>) receivers.get(cursor)).size(), "do not wait for every receiver");
                earlyQuery = true;
            }
        }
        assertTrue(earlyQuery, "unrelated publications cannot rewind the producer before its first ready pair reaches selection");
        assertTrue(demands.size() > stores.size(), "continuous pending refreshes cannot suppress fallback contacts after the first complete pass");
        assertTrue(owner.jobs().isEmpty(), "a speculative query grants no courier or stock custody");
    }
    @Test void fullColdChestIsExcludedUntilItsEquipmentSlotsFreeUp() throws Exception {
        var world = new WorldId("test:logistics-full-receiver");
        var bootstrap = FrontierBootstrapper.create(world, 140);
        var geometry = FrontierWorldState.initial(bootstrap);
        var seed = FrontierV3InitialResources.from(bootstrap, geometry.inventory()).stock().stream()
                .filter(value -> value.sources().stream().filter(source -> source.container().storage().isPresent()).count() >= 3)
                .findFirst().orElseThrow();
        var stock = seed.initial(world);
        var stores = seed.sources().stream().filter(source -> source.container().storage().isPresent()).limit(3).toList();
        var full = stores.get(1).container();
        var alternate = stores.get(2).container().storage().orElseThrow().endpoint();
        var endpoints = stores.stream().collect(java.util.stream.Collectors.toMap(source -> source.container().id(), source -> source));
        var owner = LogisticsOwnerState.fresh(new CanonicalOwnerId(world, CanonicalOwnerId.Kind.LOGISTICS, seed.settlement()), Set.of(ACTOR));
        var request = new CargoDeliveryNeed(owner.owner(), new SubjectId("delivery:full-receiver"),
                new CargoDeliveryNeed.Collect(stores.getFirst().container().storage().orElseThrow().endpoint()),
                new CargoDeliveryNeed.Material("minecraft:wheat", 1));
        var occupied = full.compartmentLayout().slots(ContainerSectionId.STOCK).stream().map(slot -> {
            var id = new SubjectId("item:receiver-tool-" + slot);
            var item = new ExactItemStack(id, seed.settlement(), "minecraft:iron_hoe", 1,
                    new InventoryCustody.ContainerSlot(full.id(), slot), new ItemCondition(250, 0));
            return ExactEquipmentState.fresh(new CanonicalOwnerId(world, CanonicalOwnerId.Kind.EXACT_CUSTODY, id), item,
                    Map.of(owner.owner(), Set.of(ActorActivityKind.COURIER)));
        }).toList();
        var cursor = planningCursor(new FrontierV3OwnedLogisticsPlanning.Input(geometry, owner, stock, endpoints,
                occupied, List.of(), List.of(request)), request);
        var receivers = cursor.getClass().getDeclaredField("latestReceivers"); receivers.setAccessible(true);
        var latest = cursor.getClass().getDeclaredField("latest"); latest.setAccessible(true);
        advanceCursor(cursor);
        var candidates = (List<?>) receivers.get(cursor);
        assertFalse(candidates.contains(full.storage().orElseThrow().endpoint()));
        assertTrue(candidates.contains(alternate));
        latest.set(cursor, new FrontierV3OwnedLogisticsPlanning.Input(geometry, owner, stock, endpoints,
                List.of(), List.of(), List.of(request)));
        advanceCursor(cursor);
        assertTrue(((List<?>) receivers.get(cursor)).contains(full.storage().orElseThrow().endpoint()));
    }
    @Test void aRoutableDeliveryPublishesWorkerWaitAndResumesWithTheSameRequest() throws Exception {
        var bootstrap = FrontierBootstrapper.create(new WorldId("test:logistics-worker-wait"), 140);
        var geometry = FrontierWorldState.initial(bootstrap);
        var seed = FrontierV3InitialResources.from(bootstrap, geometry.inventory()).stock().stream()
                .filter(value -> value.sources().stream().filter(source -> source.container().storage().isPresent()).count() > 1)
                .filter(value -> value.resources().lots().values().stream().anyMatch(lot -> lot.itemKind().equals("minecraft:wheat")))
                .findFirst().orElseThrow();
        var stock = seed.initial(bootstrap.worldId());
        var stores = seed.sources().stream().filter(value -> value.container().storage().isPresent()).toList();
        var source = stores.stream().filter(value -> FungibleResourceCustodySupport.accountsAt(stock.resources(), value.container().storage().orElseThrow().endpoint().custody()).stream()
                .anyMatch(account -> stock.resources().unclaimedQuantity(account.id(), seed.settlement(), "minecraft:wheat") > 0)).findFirst().orElseThrow();
        var destination = stores.stream().filter(value -> !value.equals(source)).findFirst().orElseThrow();
        var byId = Map.of(source.container().id(), source, destination.container().id(), destination);
        var resident = bootstrap.settlements().stream().filter(home -> home.id().equals(seed.settlement()))
                .findFirst().orElseThrow().residents().getFirst();
        var owner = LogisticsOwnerState.fresh(new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.LOGISTICS, seed.settlement()), Set.of(resident.id()));
        var request = new CargoDeliveryNeed(owner.owner(), new SubjectId("delivery:worker-wait"),
                new CargoDeliveryNeed.Relocate(source.container().storage().orElseThrow().endpoint(),
                        destination.container().storage().orElseThrow().endpoint()), new CargoDeliveryNeed.Material("minecraft:wheat", 1));
        var basis = new FrontierV3OwnedLogisticsPlanning.Input(geometry, owner, stock, byId, List.of(), List.of(), List.of(request));
        var host = new FrontierV3OwnedLogisticsPlanning(() -> {}, () -> {}, event -> {});
        var cursor = planningCursor(host, basis, request);
        var routes = PedestrianRoutePlanning.readView();
        var waiting = advanceUntilPublished(cursor, routes);
        var job = waiting.getClass().getDeclaredMethod("job"); job.setAccessible(true);
        assertEquals(Optional.empty(), job.invoke(waiting), "waiting for a worker publishes a result without granting custody");

        var activity = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, resident.id());
        var authority = ResidentAuthorityState.vacant(activity, Map.of(owner.owner(), Set.of(ActorActivityKind.COURIER)))
                .withInitialProfile(OwnedActorDeclaration.of(bootstrap).get(resident.id()).profile().orElseThrow());
        var pickup = source.container().storage().orElseThrow().endpoint();
        var access = ShipmentEndpointComposition.knowledge(geometry, List.of(pickup)).forProfile(UnitNavigationProfile.VILLAGER);
        var connected = new PedestrianContactComponents();
        StorageInteractionStations.potential(source.surface().position(), pickup.station()).stream()
                .filter(point -> access.surfacesAt(point.x(), point.z()).contains(point) && access.clearStation(point))
                .forEach(point -> connected.add(point, access));
        var group = connected.components().getFirst();
        assertTrue(group.contacts().size() > 1, "the first cargo proof has an interchangeable pickup");
        var actualPickup = group.contacts().get(1);
        var location = ActorLocation.standingOn(actualPickup, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER);
        var worker = new FrontierV3OwnedLogisticsPlanning.Worker(authority,
                new ActorActuationFacts(bootstrap.worldId(), resident.id(), location, Optional.empty(), Optional.empty(), false));
        var latest = cursor.getClass().getDeclaredField("latest"); latest.setAccessible(true);
        var workerInput = new FrontierV3OwnedLogisticsPlanning.Input(geometry, owner, stock, byId, List.of(), List.of(worker), List.of(request));
        latest.set(cursor, workerInput);
        var prepared = ((Optional<?>) job.invoke(advanceUntilPublished(cursor, routes))).orElseThrow();
        var expected = prepared.getClass().getDeclaredMethod("job"); expected.setAccessible(true);
        var offer = cursor.getClass().getDeclaredField("offer"); offer.setAccessible(true); offer.set(cursor, prepared);
        var selected = cursor.getClass().getDeclaredField("selected"); selected.setAccessible(true);
        var need = selected.get(cursor); var key = need.getClass().getDeclaredMethod("key"); key.setAccessible(true);
        var tasks = host.getClass().getDeclaredField("tasks"); tasks.setAccessible(true);
        @SuppressWarnings("unchecked") var retained = (Map<Object,Object>) tasks.get(host);
        retained.put(key.invoke(need), cursor);
        assertFalse(host.readyContinuation(false), "a guarded offer cannot continually wake a busy warehouse");
        assertEquals(Optional.empty(), host.advanceCompleted(null, workerInput, 1, false));
        assertSame(prepared, offer.get(cursor), "the grouped route remains prepared until admission opens");
        var offered = host.advanceCompleted(null, workerInput, 2, true).orElseThrow();
        assertEquals(expected.invoke(prepared), offered, "the completed route needs no new preparation grant");
        assertEquals(request.id(), offered.request());
        assertEquals(resident.id(), offered.actor());
        assertEquals(actualPickup, ((LogisticsJob.Materials) offered.cargo()).trip().take().station(),
                "TAKE uses the contact reached by the worker rather than the cargo proof representative");
    }

    private static Object advanceUntilPublished(Object cursor, PedestrianRoutePlanner routes) {
        var reads = PedestrianCalculationMemory.empty();
        for (int portion = 0; portion < 64; portion++) {
            var prepared = FrontierV3ResidentNavigation.captureStep(routes, reads, () -> advanceCursor(cursor).map(value -> (Object) value));
            if (prepared.isEmpty()) continue;
            var step = prepared.orElseThrow();
            if (step.observation().result().isPresent()) return step.observation().result().orElseThrow();
            reads = step.update().applyTo(reads);
        }
        return fail("the ready route must publish the next owner-visible outcome");
    }

    @Test void suppliedStationCanDispatchAPickupWhileTheOnwardRouteHasNoResult() throws Exception {
        var bootstrap = FrontierBootstrapper.create(new WorldId("test:logistics-station-pickup"), 140);
        var geometry = FrontierWorldState.initial(bootstrap);
        var home = bootstrap.settlements().getFirst();
        var seed = FrontierV3InitialResources.from(bootstrap, geometry.inventory()).stock().stream()
                .filter(value -> value.settlement().equals(home.id())).findFirst().orElseThrow();
        var stock = seed.initial(bootstrap.worldId());
        var warehouse = seed.sources().stream().filter(value -> value.container().storage().isPresent())
                .filter(value -> FungibleResourceCustodySupport.accountsAt(stock.resources(), value.container().storage().orElseThrow().endpoint().custody()).stream()
                        .anyMatch(account -> stock.resources().unclaimedQuantity(account.id(), home.id(), "minecraft:wheat") > 0))
                .findFirst().orElseThrow();
        var bakery = seed.sources().stream().filter(value -> value.container().productionStation()
                .filter(station -> station.capability() == ProductionStationSpec.Capability.BAKING).isPresent()).findFirst().orElseThrow();
        var endpoint = warehouse.container().storage().orElseThrow().endpoint();
        var installed = bakery.container().productionStation().orElseThrow();
        var facility = home.structures().stream().filter(value -> value.id().equals(installed.facilityId())).findFirst().orElseThrow();
        var exterior = SettlementWorkshopServicePort.forWorkplace(facility, installed.workplaceId()).exteriorApproach();
        var destination = new ShipmentEndpoint.ProductionPort(home.id(), installed, ActorContainerItemOrder.StationPort.INPUT, exterior);
        var resident = home.residents().getFirst();
        var owner = LogisticsOwnerState.fresh(new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.LOGISTICS, home.id()), Set.of(resident.id()));
        var authority = ResidentAuthorityState.vacant(new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, resident.id()),
                Map.of(owner.owner(), Set.of(ActorActivityKind.COURIER))).withInitialProfile(OwnedActorDeclaration.of(bootstrap).get(resident.id()).profile().orElseThrow());
        var location = ActorLocation.standingOn(endpoint.station(), ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER);
        var worker = new FrontierV3OwnedLogisticsPlanning.Worker(authority,
                new ActorActuationFacts(bootstrap.worldId(), resident.id(), location, Optional.empty(), Optional.empty(), false));
        var need = new CargoDeliveryNeed(owner.owner(), new SubjectId("delivery:station-before-onward"),
                new CargoDeliveryNeed.Supply(destination), new CargoDeliveryNeed.Material("minecraft:wheat", 1));
        var input = new FrontierV3OwnedLogisticsPlanning.Input(geometry, owner, stock,
                Map.of(warehouse.container().id(), warehouse, bakery.container().id(), bakery), List.of(), List.of(worker), List.of(need));
        var cursor = planningCursor(input, need);
        var routes = new PedestrianRoutePlanner() {
            @Override public PedestrianRouteResult query(PedestrianRouteGeometry view, SurfaceAnchor from, SurfaceAnchor to) {
                return new PedestrianRouteResult(PedestrianRouteResult.Status.FOUND,
                        from.equals(to) ? List.of(from) : List.of(from, to), 1, 0, "ready pickup");
            }
            @Override public PedestrianRouteResult query(PedestrianRouteRequest request, PedestrianPlanningService service) {
                if (request.extent().estimateOnly() || request.targets().contains(destination.station()))
                    return new PedestrianRouteResult(PedestrianRouteResult.Status.PLANNING, List.of(), 0, 0, "onward route pending");
                return query(request.geometry(), request.start(), request.targets().getFirst());
            }
        };
        var step = advanceUntilPublished(cursor, routes);
        var job = step.getClass().getDeclaredMethod("job"); job.setAccessible(true);
        var result = ((Optional<?>) job.invoke(step)).orElseThrow();
        var offered = result.getClass().getDeclaredMethod("job"); offered.setAccessible(true);
        var delivery = (LogisticsJob) offered.invoke(result);
        assertEquals(resident.id(), delivery.actor());
        var cargo = (LogisticsJob.Materials) delivery.cargo();
        assertEquals(warehouse.container().id(), cargo.trip().take().containerEndpoint().containerId());
        assertEquals(bakery.container().id(), cargo.trip().place().containerEndpoint().containerId());
        assertTrue(owner.jobs().isEmpty(), "the preparation itself acquires no authority or stock");
    }

    @Test void stationSupplyReopensOriginalContactsWhenItsRepresentativeRoutesCannotOffer() throws Exception {
        var bootstrap = FrontierBootstrapper.create(new WorldId("test:station-contact-representatives"), 140);
        var geometry = FrontierWorldState.initial(bootstrap);
        var home = bootstrap.settlements().getFirst();
        var seed = FrontierV3InitialResources.from(bootstrap, geometry.inventory()).stock().stream()
                .filter(value -> value.settlement().equals(home.id())).findFirst().orElseThrow();
        var stock = seed.initial(bootstrap.worldId());
        var storage = seed.sources().stream().filter(value -> value.container().storage().isPresent())
                .filter(value -> {
                    var endpoint = value.container().storage().orElseThrow().endpoint();
                    return FungibleResourceCustodySupport.accountsAt(stock.resources(), endpoint.custody()).stream()
                            .anyMatch(account -> stock.resources().unclaimedQuantity(account.id(), home.id(), "minecraft:wheat") > 0);
                }).findFirst().orElseThrow();
        var bakery = geometry.inventory().containers().values().stream().filter(value -> value.ownerId().equals(home.id()))
                .flatMap(value -> value.productionStation().stream())
                .filter(spec -> spec.capability() == ProductionStationSpec.Capability.BAKING).findFirst().orElseThrow();
        var facility = home.structures().stream().filter(value -> value.id().equals(bakery.facilityId())).findFirst().orElseThrow();
        var exterior = SettlementWorkshopServicePort.forWorkplace(facility, bakery.workplaceId()).exteriorApproach();
        var receiving = new ShipmentEndpoint.ProductionPort(home.id(), bakery, ActorContainerItemOrder.StationPort.INPUT, exterior);
        var owner = LogisticsOwnerState.fresh(new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.LOGISTICS, home.id()), Set.of(ACTOR));
        var request = new CargoDeliveryNeed(owner.owner(), new SubjectId("delivery:station-contacts"),
                new CargoDeliveryNeed.Supply(receiving), new CargoDeliveryNeed.Material("minecraft:wheat", 1));
        var cursor = planningCursor(new FrontierV3OwnedLogisticsPlanning.Input(geometry, owner, stock,
                Map.of(storage.container().id(), storage), List.of(), List.of(), List.of(request)), request);
        var fullCatalog = cursor.getClass().getDeclaredField("allContacts"); fullCatalog.setAccessible(true);
        var firstPass = new HashSet<List<SurfaceAnchor>>();
        var fallback = new HashSet<List<SurfaceAnchor>>();
        for (int portion = 0; portion < 128; portion++) {
            var attempts = fullCatalog.getBoolean(cursor) ? fallback : firstPass;
            var routes = recordingRoutes(attempts, new PedestrianRouteResult(
                    PedestrianRouteResult.Status.NO_PATH, List.of(), 1, 0, "blocked in test"));
            if (PedestrianRoutePlanning.prepareCursor(routes, PedestrianCalculationMemory.empty(), () -> advanceCursor(cursor))
                    .observation().result().isPresent()) break;
        }
        assertFalse(firstPass.isEmpty(), "the positive static contact connections still need an exact cargo route");
        assertTrue(fallback.stream().anyMatch(attempt -> !firstPass.contains(attempt)),
                "reopening the full catalog must search original contacts omitted from the first pass");
    }

    private static PedestrianRoutePlanner recordingRoutes(Collection<List<SurfaceAnchor>> attempts, PedestrianRouteResult result) {
        return new PedestrianRoutePlanner() {
            @Override public PedestrianRouteResult query(PedestrianRouteGeometry geometry, SurfaceAnchor from, SurfaceAnchor to) {
                return query(PedestrianRouteRequest.of(geometry, from, to), PedestrianPlanningService.ORDINARY);
            }
            @Override public PedestrianRouteResult query(PedestrianRouteRequest request, PedestrianPlanningService service) {
                var points = new ArrayList<SurfaceAnchor>();
                points.add(request.start());
                points.addAll(request.targets());
                attempts.add(List.copyOf(points));
                return result;
            }
        };
    }

    private static Object planningCursor(FrontierV3OwnedLogisticsPlanning.Input input, CargoDeliveryNeed request) throws Exception {
        return planningCursor(new FrontierV3OwnedLogisticsPlanning(() -> {}, () -> {}, event -> {}), input, request);
    }
    private static Object planningCursor(FrontierV3OwnedLogisticsPlanning host, FrontierV3OwnedLogisticsPlanning.Input input, CargoDeliveryNeed request) throws Exception {
        var needType = Arrays.stream(FrontierV3OwnedLogisticsPlanning.class.getDeclaredClasses()).filter(type -> type.getSimpleName().equals("Need")).findFirst().orElseThrow();
        var nc = needType.getDeclaredConstructor(CargoDeliveryNeed.class, io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.class); nc.setAccessible(true);
        var need = nc.newInstance(request, io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER);
        var type = Arrays.stream(FrontierV3OwnedLogisticsPlanning.class.getDeclaredClasses()).filter(value -> value.getSimpleName().equals("Planning")).findFirst().orElseThrow();
        var constructor = type.getDeclaredConstructor(FrontierV3OwnedLogisticsPlanning.class, FrontierV3OwnedLogisticsPlanning.Input.class, needType);
        constructor.setAccessible(true); return constructor.newInstance(host, input, need);
    }
    private static Optional<?> advanceCursor(Object cursor) {
        try { var advance = cursor.getClass().getDeclaredMethod("advance"); advance.setAccessible(true); return (Optional<?>) advance.invoke(cursor); }
        catch (ReflectiveOperationException failure) { throw new RuntimeException(failure); }
    }
    private static final WorldId WORLD = new WorldId("test:logistics-remaining-demand");
    private static final SubjectId HOME = new SubjectId("settlement:one"), ACTOR = new SubjectId("resident:one"), SOURCE = new SubjectId("container:source"), DESTINATION = new SubjectId("container:destination");
    private static final SurfaceAnchor FROM = SurfaceAnchor.at(0, 64, 0), TO = SurfaceAnchor.at(3, 64, 0);
    private static CanonicalOwnerId owner(CanonicalOwnerId.Kind kind, String id) { return new CanonicalOwnerId(WORLD, kind, new SubjectId(id)); }
    private static CargoDeliveryNeed need(int quantity) {
        return new CargoDeliveryNeed(owner(CanonicalOwnerId.Kind.PRODUCTION_STATION, "station:bakery"), new SubjectId("delivery:wheat"),
                new CargoDeliveryNeed.Supply(new ShipmentEndpoint.Storage(HOME, DESTINATION, TO, Optional.empty(), TO)), new CargoDeliveryNeed.Material("minecraft:wheat", quantity));
    }
    private static LogisticsJob offer(int quantity) {
        var work = new SubjectId("work:courier"); var cargo = new SubjectId("custody:courier"); var source = new ResourceCustody.Container(SOURCE); var target = new ResourceCustody.Container(DESTINATION); var personal = new
            ResourceCustody.Actor(ACTOR);
        var lots = quantity > 40 ? Map.of(new SubjectId("lot:first"), 40, new SubjectId("lot:second"), quantity - 40) : Map.of(new SubjectId("lot:first"), quantity);
        var take = new ActorContainerItemOrder(work, ACTOR, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(ContainerResourceAccounts.id(source), source, cargo, personal, Optional.empty(), "minecraft:wheat", lots),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(SOURCE), FROM, new ActorItemSlot.Pocket(0), 2, 1);
        var place = new ActorContainerItemOrder(work, ACTOR, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(cargo, personal, ContainerResourceAccounts.id(target), target, Optional.empty(), "minecraft:wheat", lots),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(DESTINATION), TO, new ActorItemSlot.Pocket(0), 4, 1);
        var grant = new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.ACTOR_EXECUTION, ACTOR),
                new OwnerOperationId(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.LOGISTICS, HOME), OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.COURIER, work, ActorActivityCapability.Interruption.RETAIN_CONTINUATION), ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        return new LogisticsJob(grant, need(quantity).requester(), need(quantity).id(), new LogisticsJob.Materials(new CargoTrip(take, place)), LogisticsJob.Phase.ADMITTING, FROM, Optional.empty(), 1);
    }

    @Test void aSecondStopPaysForHandlingAndCannotShortenTheConfirmedRoute() {
        long direct = LocalHaul.directTicks(100, 298, 1);
        long combined = LocalHaul.gatheredTicks(100, 200, 147, 298, 1);
        assertEquals(400, direct);
        assertEquals(450, combined);
        assertTrue(DeliveryBatching.worthwhile(3, 6, 3, direct, combined));
        assertFalse(DeliveryBatching.keepsUsefulDeadline(3, 3, direct, combined, 0));
        assertTrue(DeliveryBatching.keepsUsefulDeadline(3, 3, direct, combined, 500));
        assertTrue(DeliveryBatching.keepsUsefulDeadline(2, 3, direct, combined, 0));
        assertEquals(401, LocalHaul.gatheredTicks(100, 90, 60, 298, 1));
    }
    @Test void remainingHaulUsesRetainedBodyClockAndDoesNotTreatASegmentAsArrival() {
        var job = offer(3).advance(LogisticsJob.Phase.TO_DESTINATION);
        var owner = owner(CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, ACTOR.value());
        var body = new ActorBodyState(owner, ActorLocation.standingOn(FROM, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty());
        var vacancy = new ActorBodyTravel.Vacancy(owner, ActorBodyTravel.Vacancy.Kind.NEVER_CREATED, 0, 0, 0);
        var order = new MovementOrder(job.id(), ACTOR, 1, 1, List.of(TO), TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION);
        var detour = List.of(FROM, FROM.offset(0, 0, 1), FROM.offset(1, 0, 1), FROM.offset(2, 0, 1), FROM.offset(3, 0, 1), TO);
        var journey = new TimedKnownRoute(order, detour, 100, 10, job.grant().execution().generation());
        var moving = new ActorBodyOwnerState(body, Optional.empty(), Optional.of(new ActorBodyTravel(job.grant(), journey, vacancy)));
        assertEquals(41, job.forecastRemainingTicks(moving, 110, .1), "remaining admitted detour plus handling");
        assertEquals(11, job.forecastRemainingTicks(moving, 140, .1), "do not start the estimate again at the stale body contact");
        var segmentEnd = FROM.offset(0, 0, 2);
        var segmentOrder = new MovementOrder(job.id(), ACTOR, 2, 1, List.of(segmentEnd), TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION);
        var segment = new TimedKnownRoute(segmentOrder, List.of(FROM, FROM.offset(0, 0, 1), segmentEnd), 100, 10, job.grant().execution().generation());
        var partial = new ActorBodyOwnerState(body, Optional.empty(), Optional.of(new ActorBodyTravel(job.grant(), segment, vacancy)));
        assertEquals(61, job.forecastRemainingTicks(partial, 110, .1), "remaining segment and lower-bound onward leg plus handling");
        assertEquals(31, job.forecastRemainingTicks(new ActorBodyOwnerState(body, Optional.empty()), 110, .1), "unchanged fallback without a retained journey");
        var pickup = offer(3).advance(LogisticsJob.Phase.TO_SOURCE);
        var fromDestination = new ActorBodyState(owner, ActorLocation.standingOn(TO, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER), FencedRecoveryState.empty());
        var toSource = new MovementOrder(pickup.id(), ACTOR, 1, 1, List.of(FROM), TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION);
        var pickupTravel = new TimedKnownRoute(toSource, detour.reversed(), 100, 10, pickup.grant().execution().generation());
        var goingToSource = new ActorBodyOwnerState(fromDestination, Optional.empty(), Optional.of(new ActorBodyTravel(pickup.grant(), pickupTravel, vacancy)));
        assertEquals(72, pickup.forecastRemainingTicks(goingToSource, 110, .1), "retained approach plus estimated loaded leg and two handling effects");
        var other = new ResidentAuthorityChange.Acquire(job.admission().target(),
                new OwnerOperationId(job.admission().operation().producer(), OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 2), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.COURIER, new SubjectId("work:other"), ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var unrelated = new MovementOrder(other.successor().activityOwnerId(), ACTOR, 1, 1, List.of(TO), TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION);
        var unrelatedTravel = new TimedKnownRoute(unrelated, detour, 100, 10, other.successor().generation());
        var unfamiliarBody = new ActorBodyOwnerState(body, Optional.empty(), Optional.of(new ActorBodyTravel(new ResidentAuthorityState.Grant(other, other.successor()), unrelatedTravel, vacancy)));
        assertEquals(31, job.forecastRemainingTicks(unfamiliarBody, 110, .1), "a different execution's clock cannot be claimed for this delivery");
    }

}
