package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import java.util.*;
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
        assertFalse(FrontierV3OwnedSupplyPlanning.withdrawable(new ContainerRecord(container, home, 9), home, custody),
                "an ordinary stock entry without storage policy must be rejected before reading its endpoint");
        var endpoint = new ShipmentEndpoint.Storage(home, container, new SurfaceAnchor(new BlockPosition(2, 74, 0)), Optional.empty(), new SurfaceAnchor(new BlockPosition(2, 74, 0)));
        var warehouse = ContainerRecord.storage(container, home, 27, StorageBlockKind.BARREL,
                new ResourceStoragePolicy(endpoint, ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE));
        assertTrue(FrontierV3OwnedSupplyPlanning.withdrawable(warehouse, home, custody));
        assertFalse(FrontierV3OwnedSupplyPlanning.withdrawable(warehouse, new SubjectId("settlement:foreign"), custody));
        assertFalse(FrontierV3OwnedSupplyPlanning.withdrawable(warehouse, home, new ResourceCustody.Container(new SubjectId("container:other"))));
    }
    @Test void anUnavailableOriginClosesItsProposalWithoutFailingTheSharedNativeTurn() {
        var refused = java.util.concurrent.CompletableFuture.supplyAsync(() -> FrontierV3OwnedSupplyPlanning.prepareSelection(() -> {
            throw new KnownPedestrianNavigation.RouteUnavailable("retained departure violates known hard scope");
        }));
        var result = refused.join().orElseThrow();
        assertTrue(result.complete()); assertTrue(result.selected().isEmpty());
        assertTrue(result.gate().contains("retained departure"), "retain the diagnostic cause without authorizing a transfer");
        assertTrue(FrontierV3OwnedSupplyPlanning.prepareSelection(() -> {
            throw new KnownPedestrianNavigation.RouteUnavailable(PedestrianRouteResult.Status.PLANNING, "still preparing");
        }).isEmpty(), "pending work must not become a conclusive refusal");
        assertThrows(IllegalStateException.class, () -> FrontierV3OwnedSupplyPlanning.prepareSelection(() -> {
            throw new IllegalStateException("unexpected calculation failure");
        }), "unexpected errors must remain visible");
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
