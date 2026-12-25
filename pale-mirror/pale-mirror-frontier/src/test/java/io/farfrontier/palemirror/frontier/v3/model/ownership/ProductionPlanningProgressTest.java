package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ProductionPlanningProgressTest {
    private static final WorldId WORLD = new WorldId("test:pickup-progress");
    private static final SubjectId HOME = id("home"), ACTOR = id("courier"), JOB = id("job"), HAND = id("hand");
    private static final SubjectId A = id("first"), B = id("second"), DEST = id("oven"), X = id("lot-x"), Y = id("lot-y");
    private static final CanonicalOwnerId LOGISTICS = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.LOGISTICS, HOME);
    private static final CanonicalOwnerId OVEN = new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.PRODUCTION_STATION, DEST);
    private static final SurfaceAnchor FLOOR = new SurfaceAnchor(new BlockPosition(0, 64, 0));
    private static SubjectId id(String value) { return new SubjectId("test:" + value); }
    private static ResourceCustody.Container container(SubjectId id) { return new ResourceCustody.Container(id); }
    private static ActorContainerItemOrder order(SubjectId source, SubjectId destination, SubjectId lot, boolean take) {
        return new ActorContainerItemOrder(JOB, ACTOR, take ? ActorContainerItemOrder.Direction.TAKE : ActorContainerItemOrder.Direction.PLACE,
                new ActorContainerItemOrder.Portion.Fungible(source, take ? container(source) : new ResourceCustody.Actor(ACTOR),
                        destination, take ? new ResourceCustody.Actor(ACTOR) : container(destination), Optional.empty(), "minecraft:wheat", Map.of(lot, 4)),
                new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(take ? source : destination), FLOOR, new ActorItemSlot.Pocket(0), 1, 1);
    }
    private static LogisticsJob job() {
        var acquire = new ResidentAuthorityChange.Acquire(new CanonicalOwnerId(WORLD, CanonicalOwnerId.Kind.ACTOR_EXECUTION, ACTOR),
                new OwnerOperationId(LOGISTICS, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1), 0, Optional.empty(),
                new ResidentAuthorityChange.Activity(ActorActivityKind.COURIER, JOB, ActorExecutionComposition.CAPABILITIES.require(ActorActivityKind.COURIER).interruption()),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        var trip = new CargoTrip(order(A, HAND, X, true), order(HAND, DEST, X, false)).addPickup(order(B, HAND, Y, true));
        return new LogisticsJob(acquire, OVEN, id("request"), new LogisticsJob.Materials(trip), LogisticsJob.Phase.TAKE, FLOOR,
                Optional.empty(), 1, Optional.of(new EconomicResourceUse(id("batch"), OVEN, container(DEST), "minecraft:wheat")));
    }
    private static FungibleResourceLedger stock(Map<SubjectId, Map<SubjectId, Integer>> quantities) {
        var accounts = new HashMap<SubjectId, CustodyAccount>();
        quantities.forEach((id, lots) -> accounts.put(id, new CustodyAccount(id, id.equals(HAND) ? new ResourceCustody.Actor(ACTOR) : container(id), lots, Map.of())));
        return new FungibleResourceLedger(Map.of(X, new ResourceLot(X, HOME, "minecraft:wheat", 4, "harvest", List.of()),
                Y, new ResourceLot(Y, HOME, "minecraft:wheat", 4, "harvest", List.of())), Map.of(), accounts, Map.of());
    }
    @Test void gatheringAtTwoSourcesKeepsThePreparedDecisionThroughBothPickupsButNotThroughPlaceOrCancellation() {
        var start = stock(Map.of(A, Map.of(X, 4), B, Map.of(Y, 4)));
        var original = job();
        var middle = stock(Map.of(HAND, Map.of(X, 4), B, Map.of(Y, 4)));
        var next = original.cargo(new LogisticsJob.Materials(((LogisticsJob.Materials) original.cargo()).trip().advancePickup()), LogisticsJob.Phase.TAKE);
        assertEquals(ProductionPlanningProgress.Result.PICKUP_PROGRESS,
                ProductionPlanningProgress.compare(start, List.of(original), middle, List.of(next)));
        var carried = stock(Map.of(HAND, Map.of(X, 4, Y, 4)));
        var travelling = next.advance(LogisticsJob.Phase.TO_DESTINATION);
        assertEquals(ProductionPlanningProgress.Result.PICKUP_PROGRESS,
                ProductionPlanningProgress.compare(start, List.of(original), carried, List.of(travelling)));
        assertEquals(ProductionPlanningProgress.Result.PICKUP_PROGRESS,
                ProductionPlanningProgress.compare(middle, List.of(next), carried, List.of(travelling)));
        var delivered = stock(Map.of(DEST, Map.of(X, 4, Y, 4)));
        assertEquals(ProductionPlanningProgress.Result.DELIVERY_CHANGED,
                ProductionPlanningProgress.compare(start, List.of(original), delivered, List.of(travelling.advance(LogisticsJob.Phase.CLEARING))));
        assertEquals(ProductionPlanningProgress.Result.DELIVERY_CHANGED,
                ProductionPlanningProgress.compare(start, List.of(original), start, List.of(original.abandonedAt(FLOOR))));
    }
    @Test void conservationDoesNotAuthorizeAnotherRecipientOrAManifestChange() {
        var start = stock(Map.of(A, Map.of(X, 4), B, Map.of(Y, 4))); var original = job();
        var elsewhere = stock(Map.of(id("unrelated"), Map.of(X, 4), B, Map.of(Y, 4)));
        assertEquals(ProductionPlanningProgress.Result.CUSTODY_CHANGED,
                ProductionPlanningProgress.compare(start, List.of(original), elsewhere, List.of(original)));
        var trip = ((LogisticsJob.Materials) original.cargo()).trip().firstOnly();
        var changed = original.cargo(new LogisticsJob.Materials(trip), LogisticsJob.Phase.TAKE);
        assertEquals(ProductionPlanningProgress.Result.DELIVERY_CHANGED,
                ProductionPlanningProgress.compare(start, List.of(original), start, List.of(changed)));
        assertEquals(ProductionPlanningProgress.Result.CUSTODY_CHANGED,
                ProductionPlanningProgress.compare(start, List.of(original), stock(Map.of(DEST, Map.of(X, 4, Y, 4))), List.of(original)),
                "a not-yet-published PLACE is still a destination change, not a pickup");
    }

    @Test void aLoadedPortionCannotMoveBackToStorageUnderTheSameManifest() {
        var original = job();
        var carried = stock(Map.of(HAND, Map.of(X, 4, Y, 4)));
        var partialReturn = stock(Map.of(HAND, Map.of(X, 4, Y, 2), B, Map.of(Y, 2)));
        assertEquals(ProductionPlanningProgress.Result.CUSTODY_CHANGED,
                ProductionPlanningProgress.compare(carried, List.of(original), partialReturn, List.of(original)));
    }
}
