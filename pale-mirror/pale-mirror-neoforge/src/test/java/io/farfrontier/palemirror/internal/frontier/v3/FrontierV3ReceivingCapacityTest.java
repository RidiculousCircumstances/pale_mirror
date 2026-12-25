package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3ReceivingCapacityTest {
    private static final SubjectId HOME = new SubjectId("town:receiving"), STORE = new SubjectId("container:receiver"), ACTOR = new SubjectId("resident:courier");
    private static final WorldId WORLD = new WorldId("test:receiving-capacity");
    private static CanonicalOwnerId owner(CanonicalOwnerId.Kind kind) { return new CanonicalOwnerId(WORLD, kind, HOME); }
    private static ResourceStockSource source() { return ResourceStockSource.fresh(owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY), STORE); }
    private static ActorContainerItemOrder place() {
        var destination = new ResourceCustody.Container(STORE);
        return new ActorContainerItemOrder(new SubjectId("delivery:material"), ACTOR, ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(new SubjectId("custody:carried"), new ResourceCustody.Actor(ACTOR), ContainerResourceAccounts.id(destination), destination,
                        Optional.empty(), "minecraft:coal", Map.of(new SubjectId("lot:material"), 1)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(STORE), SurfaceAnchor.at(0, 65, 0), new ActorItemSlot.Pocket(0), 1, 1);
    }
    private static void outcome(FrontierV3ReceivingCapacity.Result result, FrontierV3FollowingApproach.Readiness readiness, LogisticsReview.Receiving wait) {
        assertEquals(readiness, result.readiness()); assertEquals(wait, result.waiting());
    }
    @Test void unavailableHotAndLoadingSourcesDoNotReadColdCapacityOrFuel() {
        var fresh = source();
        var loading = fresh.begin(new OwnerOperationId(owner(CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION), OwnerOperationId.Kind.RESOURCE_SOURCE_LOAD, 1), List.of(), fresh.savedExactImage());
        var hot = loading.loaded(loading.loading().orElseThrow());
        var conflict = new ResourceStockSource(fresh.owner(), STORE, 0, ResourceStockSource.Phase.CONFLICT, List.of(), fresh.savedExactImage(), Optional.empty(), 0, Optional.empty());
        for (var source : Arrays.asList(null, conflict, hot, loading)) {
            var result = FrontierV3ReceivingCapacity.decide(source, FungibleResourceLedger.empty(), place(),
                    () -> { fail("no cold measurement at this phase"); return Optional.empty(); }, () -> { fail("no fuel decision at this phase"); return false; });
            outcome(result, source == hot ? FrontierV3FollowingApproach.Readiness.REACHABLE : source == loading ? FrontierV3FollowingApproach.Readiness.WAITING : FrontierV3FollowingApproach.Readiness.UNAVAILABLE,
                    source == loading ? LogisticsReview.Receiving.SOURCE_PUBLICATION : LogisticsReview.Receiving.READY);
        }
    }
    @Test void missingColdMeasurementWaitsForPublicationButKnownSpaceDoesNotAskForFuel() {
        outcome(FrontierV3ReceivingCapacity.decide(source(), FungibleResourceLedger.empty(), place(), Optional::empty,
                () -> { fail("missing measurement is not a fuel-capacity decision"); return false; }), FrontierV3FollowingApproach.Readiness.WAITING, LogisticsReview.Receiving.SOURCE_PUBLICATION);
        var capacity = new ColdContainerCapacity(owner(CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION), source(), ContainerCompartmentLayout.stock(1), Set.of());
        outcome(FrontierV3ReceivingCapacity.decide(source(), FungibleResourceLedger.empty(), place(), () -> Optional.of(capacity),
                () -> { fail("room is already available"); return false; }), FrontierV3FollowingApproach.Readiness.REACHABLE, LogisticsReview.Receiving.READY);
    }
    @Test void exactOccupiedSlotNeedsAConfirmedFuelWaitOtherwiseReceiverIsUnavailable() {
        var occupied = new ColdContainerCapacity(owner(CanonicalOwnerId.Kind.RESOURCE_PHYSICAL_EXECUTION), source(), ContainerCompartmentLayout.stock(1), Set.of(0));
        for (boolean waiting : List.of(false, true)) {
            var calls = new ArrayList<String>();
            var result = FrontierV3ReceivingCapacity.decide(source(), FungibleResourceLedger.empty(), place(), () -> { calls.add("capture"); return Optional.of(occupied); },
                    () -> { calls.add("fuel"); return waiting; });
            assertEquals(List.of("capture", "fuel"), calls);
            outcome(result, waiting ? FrontierV3FollowingApproach.Readiness.WAITING : FrontierV3FollowingApproach.Readiness.UNAVAILABLE,
                    waiting ? LogisticsReview.Receiving.CAPACITY : LogisticsReview.Receiving.READY);
        }
    }
}
