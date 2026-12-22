package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.SettlementActivityCodec;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentResourceStock;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3SupplyWaitIdentityTest {
    @Test void aLoadingReceiverCanBeSelectedOnlyWhenTheVisitorHasItsNativeSourceExecutor() {
        var world = new WorldId("test:cargo-loading-receiver"); var home = new SubjectId("settlement:one");
        var owner = new io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId(world,
                io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId.Kind.RESOURCE_CUSTODY, home);
        var physical = new io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId(world,
                io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION, home);
        var fresh = io.farfrontier.palemirror.frontier.v3.model.ownership.ResourceStockSource.fresh(owner, new SubjectId("container:one"));
        var loading = fresh.begin(new io.farfrontier.palemirror.frontier.v3.model.ownership.OwnerOperationId(physical,
                io.farfrontier.palemirror.frontier.v3.model.ownership.OwnerOperationId.Kind.RESOURCE_SOURCE_LOAD, 1), List.of(), fresh.savedExactImage());
        assertTrue(FrontierV3OwnedCargo.available(loading, true, true), "discovery must permit walking while the exact receiver loads");
        assertFalse(loading.permitsCold(), "a selected visit does not grant canonical transfer access");
        assertFalse(FrontierV3OwnedCargo.available(loading, true, false), "a visitor without native-source execution cannot use this receiver");
        assertFalse(FrontierV3OwnedCargo.available(loading, false, true), "native-body visits still require their observed HOT endpoint");
        assertTrue(FrontierV3OwnedCargo.available(loading.loaded(loading.loading().orElseThrow()), true, true));
    }
    @Test void stockEntriesWithoutWarehouseCapabilityCannotBecomeSupplySources() {
        var home = new SubjectId("settlement:supply-capability"); var container = new SubjectId("container:supply-capability");
        var custody = new ResourceCustody.Container(container);
        var bootstrap = FrontierBootstrapper.create(new WorldId("test:warehouse-capability"), 140);
        assertFalse(ShipmentEndpointComposition.withdrawal(bootstrap, new ContainerRecord(container, home, 9), home, custody, false).isPresent(),
                "an ordinary stock entry without storage policy must be rejected before reading its endpoint");
        var endpoint = new ShipmentEndpoint.Storage(home, container, new SurfaceAnchor(new BlockPosition(2, 74, 0)), Optional.empty(), new SurfaceAnchor(new BlockPosition(2, 74, 0)));
        var warehouse = ContainerRecord.storage(container, home, 27, StorageBlockKind.BARREL,
                new ResourceStoragePolicy(endpoint, ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE));
        assertTrue(ShipmentEndpointComposition.withdrawal(bootstrap, warehouse, home, custody, false).isPresent());
        assertFalse(ShipmentEndpointComposition.withdrawal(bootstrap, warehouse, new SubjectId("settlement:foreign"), custody, false).isPresent());
        assertFalse(ShipmentEndpointComposition.withdrawal(bootstrap, warehouse, home, new ResourceCustody.Container(new SubjectId("container:other")), false).isPresent());
    }
    @Test void finishedOutputRequiresExplicitConsumerAccessAndNeverExposesInputOrFuel() {
        var bootstrap = FrontierBootstrapper.create(new WorldId("test:output-withdrawal"), 140);
        var state = FrontierWorldState.initial(bootstrap);
        var container = state.inventory().containers().values().stream().filter(value -> value.productionStation().isPresent()).findFirst().orElseThrow();
        var spec = container.productionStation().orElseThrow(); var home = container.ownerId();
        var output = spec.custody(ActorContainerItemOrder.StationPort.OUTPUT);
        assertTrue(ShipmentEndpointComposition.withdrawal(bootstrap, container, home, output, false).isEmpty());
        var selected = ShipmentEndpointComposition.withdrawal(bootstrap, container, home, output, true).orElseThrow();
        assertEquals(new ActorContainerItemOrder.ContainerEndpoint.FungibleStation(spec, ActorContainerItemOrder.StationPort.OUTPUT), selected.pickupPort());
        assertTrue(ShipmentEndpointComposition.withdrawal(bootstrap, container, home, spec.custody(ActorContainerItemOrder.StationPort.INPUT), true).isEmpty());
        if (spec.fuelSlot().isPresent()) assertTrue(ShipmentEndpointComposition.withdrawal(bootstrap, container, home, spec.custody(ActorContainerItemOrder.StationPort.FUEL), true).isEmpty());
        assertTrue(ShipmentEndpointComposition.withdrawal(bootstrap, container, new SubjectId("settlement:foreign"), output, true).isEmpty());
        var actor = new SubjectId("resident:diner"); var claim = new SubjectId("claim:output-meal"); var account = new SubjectId("custody:diner");
        var household = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, home);
        var authority = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, actor);
        var admission = new ResidentAuthorityChange.Acquire(authority, new OwnerOperationId(household, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0,
                Optional.empty(), new ResidentAuthorityChange.Activity(ActorActivityKind.MEAL, claim, ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.MEAL).interruption()),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var lot = new SubjectId("lot:finished-bread"); var lots = Map.of(lot, 2); var point = spec.workerStation();
        var supply = new ActorContainerItemOrder(claim, actor, ActorContainerItemOrder.Direction.TAKE,
                new ActorContainerItemOrder.Portion.Fungible(ContainerResourceAccounts.id(output), output, account, new ResourceCustody.Actor(actor), Optional.empty(), FoodCatalog.BREAD, lots),
                selected.pickupPort(), point, new ActorItemSlot.Pocket(0), 1, 1);
        var meal = new ResidentMeal(actor, home, new ResidentFoodSource.Storage(home, container.id(), ContainerResourceAccounts.id(output), supply.actorSlot()), point,
                new MealDestination.DiningArea(spec.facilityId(), "dining"), account, new FoodPortion(FoodCatalog.BREAD, 500, lots), claim, Optional.empty(), ResidentMeal.Phase.MOVE, 0,
                Optional.empty(), Optional.empty(), Optional.empty(), admission.successor());
        var retained = new SettlementActivityState.Meal(admission, meal, supply, SettlementActivityState.Stage.ADMITTING, 0, point, point, Optional.empty());
        var householdState = new SettlementActivityState(household, 1, Map.of(actor, new SettlementActivityState.Person(
                ResidentNutrition.nourishedAtTick(0, bootstrap.ruleset().residentLife()), ResidentStarvation.NONE, Optional.of(retained), 0, Optional.empty())), Optional.empty());
        assertEquals(householdState, SettlementActivityCodec.snapshot(SettlementActivityCodec.snapshot(householdState)));
        var grant = new ResidentAuthorityState.Grant(admission, admission.successor());
        var borrow = new ResourceStockChange.Borrow(new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, home),
                new OwnerOperationId(household, OwnerOperationId.Kind.RESOURCE_BORROW, 1), household, grant);
        assertDoesNotThrow(() -> ResourceStockTransferScope.require(borrow, supply), "the admitted meal must reach the common HOT/COLD transfer scope");
        assertThrows(IllegalArgumentException.class, () -> new ActorSupplyVisit(new ActorExecutionId(actor, ActorActivityKind.GUARD, claim, 1), home, supply, Optional.empty()),
                "the meal opt-in must not change another consumer's port policy");

    }
    @Test void anUnavailableOriginClosesItsProposalWithoutFailingTheSharedNativeTurn() {
        var refused = java.util.concurrent.CompletableFuture.supplyAsync(() -> FrontierV3OwnedSupplyPlanning.prepareSelection(() -> {
            throw new KnownPedestrianNavigation.RouteUnavailable("retained departure violates known hard scope");
        }));
        var result = refused.join().orElseThrow();
        assertTrue(result.complete()); assertTrue(result.selected().isEmpty());
        assertTrue(result.gate().contains("retained departure"), "retain the diagnostic cause without authorizing a transfer");
        for (var status : List.of(PedestrianRouteResult.Status.PLANNING, PedestrianRouteResult.Status.UNKNOWN_GEOMETRY,
                PedestrianRouteResult.Status.SAFETY_LIMIT)) {
            assertTrue(FrontierV3OwnedSupplyPlanning.prepareSelection(() -> {
                throw new KnownPedestrianNavigation.RouteUnavailable(status, "still preparing");
            }).isEmpty(), "unresolved " + status + " must not refuse the proposal or authorize a transfer");
        }
        assertThrows(IllegalStateException.class, () -> FrontierV3OwnedSupplyPlanning.prepareSelection(() -> {
            throw new IllegalStateException("unexpected calculation failure");
        }), "unexpected errors must remain visible");
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    void mealPickupUsesAReachableContactAndRejectsAMultiTargetProposalRefusedByExecution(boolean firstRefused) throws Exception {
        var bootstrap = FrontierBootstrapper.create(new WorldId("test:meal-pickup-contact-fallback"), 140);
        var geometry = FrontierWorldState.initial(bootstrap);
        var seed = FrontierV3InitialResources.from(bootstrap, geometry.inventory()).stock().getFirst();
        var stock = seed.initial(bootstrap.worldId());
        var source = seed.sources().stream().filter(value -> value.container().storage().isPresent()).findFirst().orElseThrow();
        var endpoint = source.container().storage().orElseThrow().endpoint();
        var account = FungibleResourceCustodySupport.accountsAt(stock.resources(), endpoint.custody()).stream()
                .filter(value -> stock.resources().unclaimedQuantity(value.id(), seed.settlement(), "minecraft:wheat") > 0)
                .findFirst().orElseThrow();
        var indexed = new PersistentResourceStock.SupplyAccount(account, Map.of(), Map.of(), List.of());
        var stockView = new PersistentResourceStock.Indexed(stock, List.of(account), Map.of(), Map.of(), Set.of(), Set.of(), Map.of(),
                new PersistentResourceStock.SupplyView(Map.of(account.id(), indexed), Set.of()), List.of());
        var profile = UnitNavigationProfile.VILLAGER;
        var knowledge = ShipmentEndpointComposition.knowledge(geometry, List.of(endpoint)).forProfile(profile);
        var contacts = StorageInteractionStations.potential(source.surface().position(), endpoint.station()).stream()
                .filter(point -> knowledge.surfacesAt(point.x(), point.z()).contains(point) && knowledge.clearStation(point))
                .sorted(Comparator.comparingInt(SurfaceAnchor::x).thenComparingInt(SurfaceAnchor::z).thenComparingInt(SurfaceAnchor::y))
                .toList();
        var excluded = contacts.getFirst();
        var fallback = contacts.getLast();
        var declaration = bootstrap.settlements().stream().filter(town -> town.id().equals(seed.settlement())).findFirst().orElseThrow().residents().getFirst();
        var actor = declaration.id();
        var inaccessible = contacts.stream().filter(point -> !point.equals(excluded) && !point.equals(fallback)).findFirst().orElseThrow();
        var execution = new ActorExecutionId(actor, ActorActivityKind.MEAL, new SubjectId("claim:pickup"), 1);
        var body = new ActorActuationFacts(bootstrap.worldId(), actor, ActorLocation.standingOn(fallback, ActorKind.RESIDENT, profile),
                Optional.empty(), Optional.empty(), false);
        var input = new FrontierV3OwnedSupplyPlanning.Input(geometry, seed.settlement(), execution, 1, 1,
                new SubjectId("custody:test-meal"), "minecraft:wheat", body, stockView, Map.of(source.container().id(), source), current -> knowledge,
                1, 1, Set.of(excluded), List.of(), Optional.empty(), Map.of(), false, false,
                Optional.of(HumanPopulation.initialProfile(bootstrap, declaration, 0)));
        var clazz = Arrays.stream(FrontierV3OwnedSupplyPlanning.class.getDeclaredClasses())
                .filter(type -> type.getSimpleName().equals("Planning")).findFirst().orElseThrow();
        var constructor = clazz.getDeclaredConstructor(FrontierV3OwnedSupplyPlanning.Input.class, boolean.class);
        constructor.setAccessible(true);
        var cursor = constructor.newInstance(input, true);
        var advance = clazz.getDeclaredMethod("advance"); advance.setAccessible(true);
        var seen = new ArrayList<PedestrianRouteRequest>();
        PedestrianRoutePlanner routes = new PedestrianRoutePlanner() {
            public PedestrianRouteResult query(PedestrianRouteGeometry world, SurfaceAnchor from, SurfaceAnchor to) {
                throw new AssertionError("the meal should submit one request for its eligible contact set");
            }
            public PedestrianRouteResult query(PedestrianRouteRequest request, PedestrianPlanningService service) {
                seen.add(request);
                if (firstRefused && seen.size() == 1) return new PedestrianRouteResult(PedestrianRouteResult.Status.SEGMENT_READY, List.of(fallback), 1, 0,
                        "coarse representative", Optional.empty(), Set.of(), Optional.of(inaccessible));
                if (firstRefused && seen.size() == 2) return new PedestrianRouteResult(PedestrianRouteResult.Status.NO_PATH, List.of(), 1, 0, "closed component");
                return new PedestrianRouteResult(PedestrianRouteResult.Status.FOUND, List.of(fallback), 1, 0, "already at contact");
            }
        };
        Optional<FrontierV3OwnedSupplyPlanning.Result> result = Optional.empty();
        for (int portion = 0; portion < 64 && result.isEmpty(); portion++) {
            var prepared = PedestrianRoutePlanning.prepareCursor(routes, PedestrianCalculationMemory.empty(), () -> {
                try { return (Optional<?>) advance.invoke(cursor); }
                catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
            });
            result = prepared.observation().result().map(FrontierV3OwnedSupplyPlanning.Result.class::cast);
        }
        assertEquals(firstRefused ? 3 : 1, seen.size());
        if (firstRefused) {
            assertEquals(PedestrianRouteExtent.COLD_CONNECTION, seen.get(1).extent());
            assertEquals(List.of(inaccessible), seen.get(1).targets());
            assertFalse(seen.get(2).targets().contains(inaccessible));
        }
        assertTrue(seen.getFirst().multipleTargets());
        assertFalse(seen.getFirst().targets().contains(excluded));
        var order = result.orElseThrow().selected().orElseThrow().order();
        assertEquals(fallback, order.station());
        assertEquals(source.container().id(), order.containerEndpoint().containerId());
        assertEquals(account.id(), ((ActorContainerItemOrder.Portion.Fungible) order.portion()).sourceAccountId());
    }

    @Test void abandoningHungryResidentsMealSearchCannotDeleteTheirProductionWait() {
        var world = new WorldId("test:independent-supply-waits"); var home = new SubjectId("settlement:one"); var actor = new SubjectId("resident:one");
        var meal = new ActorExecutionId(actor, ActorActivityKind.MEAL, new SubjectId("claim:meal"), 7);
        var work = new ActorExecutionId(actor, ActorActivityKind.PRODUCTION, new SubjectId("work:production"), 7);
        var mealKey = FrontierV3OwnedSupplyPlanning.waitKey(world, home, meal, 2, 1);
        var workKey = FrontierV3OwnedSupplyPlanning.waitKey(world, home, work, 2, 1);
        var waits = new PedestrianPreparationWaitIndex();
        var pending = new PedestrianRoutePlanning.Prepared<>(new PedestrianRoutePlanning.Observation<>(false, List.of(), PedestrianCalculationMemory.empty()), Map.of());
        waits.retain(mealKey, pending); waits.retain(workKey, pending);
        waits.remove(mealKey);
        assertTrue(waits.contains(workKey), "a competing proposal cannot retire the producer's route subscription");
        assertNotEquals(workKey, FrontierV3OwnedSupplyPlanning.waitKey(world, home, work, 3, 1), "separate material goals cannot alias");
        assertNotEquals(workKey, FrontierV3OwnedSupplyPlanning.waitKey(world, home,
                new ActorExecutionId(actor, ActorActivityKind.PRODUCTION, new SubjectId("work:replacement"), 7), 2, 1));
    }
}
