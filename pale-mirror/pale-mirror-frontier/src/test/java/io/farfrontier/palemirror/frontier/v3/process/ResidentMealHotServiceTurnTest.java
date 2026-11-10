package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ResidentMealHotServiceTurnTest {
    @Test
    void secondHotArrivalWaitsForTheFirstResidentInsteadOfChangingItsMeal() {
        var fixture = visitors(true);
        var state = fixture.state(); var first = fixture.first(); var second = fixture.second();
        var service = ResourceStorageAccess.at(state, state.humanPopulation().meals().get(first).depotId()).interactionStation(state);
        ResidentMealHotArrived firstArrival = new ResidentMealHotArrived(first,
                state.ambientLeases().get(first).revision(), service.standingBody(), ModeledActorBodyFacts.hotObservation(
                        state, state.humanPopulation().meals().get(first).executionId(), state.ambientLeases().get(first).revision()));
        FrontierWorldState uninspected = state;
        assertThrows(IllegalArgumentException.class, () -> ResidentMealProcess.reduceHotArrived(uninspected, first, firstArrival),
                "a family arrival cannot install the station position");
        state = ModeledActorBodyFacts.inspected(state, first, service.standingBody());
        FrontierWorldState inspected = state;
        var captured = firstArrival.observation().actuation();
        var foreignBody = new ActorHotObservation(new ActorActuationId(new ActorBodyId(first,
                captured.body().physicalEpoch() + 1L), captured.execution()), firstArrival.ambientRevision());
        assertThrows(IllegalArgumentException.class, () -> ResidentMealProcess.reduceHotArrived(inspected, first,
                new ResidentMealHotArrived(first, firstArrival.ambientRevision(), service.standingBody(), foreignBody)),
                "a matching actor and station cannot authorize another body epoch");
        var codecs = io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition.payloadCodecs();
        assertEquals(firstArrival, codecs.decode(firstArrival.type(), codecs.encode(firstArrival)));
        assertTrue(ResidentMealProcess.hotArrivalHasServiceTurn(state, first, firstArrival));
        state = ResidentMealProcess.reduceHotArrived(state, first, firstArrival);
        assertEquals(inspected.actorLocations(), state.actorLocations(), "arrival changes meal phase, never physical pose");
        state = ModeledActorBodyFacts.inspected(state, second, service.standingBody());
        ResidentMealHotArrived secondArrival = new ResidentMealHotArrived(second,
                state.ambientLeases().get(second).revision(), service.standingBody(), ModeledActorBodyFacts.hotObservation(
                        state, state.humanPopulation().meals().get(second).executionId(), state.ambientLeases().get(second).revision()));
        assertFalse(ResidentMealProcess.hotArrivalHasServiceTurn(state, second, secondArrival));
        assertEquals(ResidentMeal.Phase.MOVE, state.humanPopulation().meals().get(second).phase());
        FrontierWorldState occupied = state;
        assertThrows(IllegalArgumentException.class, () -> ResidentMealProcess.reduceHotArrived(
                occupied, second, secondArrival));
    }

    @Test void anOlderVisitorAlreadyWaitingIsNotOvertakenByCloserNewArrivalsOrMovedByArbitration() {
        var fixture = visitors(true); var state = fixture.state();
        var first = fixture.first(); var second = fixture.second();
        var id = state.humanPopulation().meals().get(first).depotId();
        var point = ServiceBoundaryComposition.geometry(state, ServiceBoundaryComposition.declaration(state, id).identity());
        var pockets = point.waitingSurfaces().stream().sorted(java.util.Comparator
                .comparingLong((SurfaceAnchor p) -> point.boundary().distanceFrom(p.standingBody()))
                .thenComparingInt(SurfaceAnchor::x).thenComparingInt(SurfaceAnchor::z)).toList();
        var near = pockets.getFirst(); var far = pockets.getLast();
        assertTrue(point.boundary().distanceFrom(far.standingBody()) > point.boundary().distanceFrom(near.standingBody()),
                "the older visitor must be further away to reproduce distance-based overtaking");
        state = state.withActorBody(first, far.standingBody()).withActorBody(second, near.standingBody());
        var retained = state;
        var capability = new ResidentMealServiceAccess();
        assertTrue(capability.demands(state,id).stream().allMatch(d -> d.presence() == ServiceAccessDemand.Presence.WAITING));
        assertTrue(ResidentMealServiceAccess.available(state,id,first));
        assertFalse(ResidentMealServiceAccess.available(state,id,second));
        assertEquals(retained.inventory(),state.inventory());
        assertEquals(retained.actorLocations(),state.actorLocations());
        assertEquals(retained.humanPopulation(),state.humanPopulation());
        var codec = new io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec();
        var recovered = codec.decode(codec.encode(state));
        assertTrue(ResidentMealServiceAccess.available(recovered,id,first), "the queue derives from retained requests and actual pockets after restart");
        var remote = state.withActorBody(first, far.standingBody().offset(200,0,0));
        assertTrue(ResidentMealServiceAccess.available(remote,id,second), "a remote older declaration cannot reserve a local queue turn");
        for (var unavailable : List.of(AmbientLeaseStatus.PREPARED, AmbientLeaseStatus.DRAINING,
                AmbientLeaseStatus.UNKNOWN_AFTER_RESTART)) {
            var pendingLeases = new java.util.LinkedHashMap<>(state.ambientLeases());
            pendingLeases.put(first, pendingLeases.get(first).withStatus(unavailable));
            var pending = state.withChanges(FrontierWorldStateUpdate.begin().ambientLeases(pendingLeases));
            assertEquals(ServiceAccessDemand.Presence.APPROACH, capability.demands(pending,id).stream()
                    .filter(d -> d.identity().actorId().equals(first)).findFirst().orElseThrow().presence());
            assertTrue(ResidentMealServiceAccess.available(pending,id,second),
                    "a prepared, retiring or unrecovered body cannot reserve a new physical queue turn");
        }
        var occupied = state.withActorBody(second, point.station().standingBody());
        assertFalse(ResidentMealServiceAccess.available(occupied,id,first), "queue age cannot revoke the actual occupant's atomic turn");
        assertTrue(ResidentMealServiceAccess.available(occupied,id,second));
    }

    @Test void coldWaitingVisitorsKeepIndependentTravelUntilTheAtomicInteraction() {
        var fixture = visitors(false); var state = fixture.state();
        var first = fixture.first(); var second = fixture.second();
        var id = state.humanPopulation().meals().get(first).depotId();
        var point = ServiceBoundaryComposition.geometry(state, ServiceBoundaryComposition.declaration(state,id).identity());
        var pockets = point.waitingSurfaces().stream().sorted(java.util.Comparator.comparingInt(SurfaceAnchor::x)
                .thenComparingInt(SurfaceAnchor::z)).toList();
        assertTrue(pockets.size() >= 2);
        state = state.withActorBody(first,pockets.getFirst().standingBody()).withActorBody(second,pockets.getLast().standingBody());
        assertTrue(ActorExecutionCoordinator.coldAvailable(state,first));
        assertTrue(ActorExecutionCoordinator.coldAvailable(state,second));
        assertTrue(ResidentMealServiceAccess.available(state,id,first));
        assertTrue(ResidentMealServiceAccess.available(state,id,second));
    }

    private record HotVisitors(FrontierWorldState state, SubjectId first, SubjectId second) { }
    private static HotVisitors visitors(boolean hot) {
        FrontierWorldState initial = FrontierWorldState.initial(FrontierBootstrapper.create(
                new WorldId("frontier:resident-hot-service-turn"), 421L));
        Settlement settlement = initial.bootstrap().settlements().getFirst();
        SubjectId first = settlement.residents().get(0).id();
        SubjectId second = settlement.residents().get(1).id();
        SubjectId depot = FrontierWorldState.depotId(settlement.id());
        var bread = initial.inventory().fungibleResources().transformCold(
                ReferenceContainerCustody.scopeId(depot),
                Map.of(new SubjectId("lot:bootstrap-1-wheat"), 64), Map.of(),
                new ResourceLot(new SubjectId("lot:hot-service-bread"), settlement.id(),
                        ResidentMeal.BREAD_KIND, 64, "test", List.of()));
        FrontierWorldState state = initial.withChanges(FrontierWorldStateUpdate.begin()
                .inventory(initial.inventory().withFungibleResources(bread))
                .humanPopulation(initial.humanPopulation().accrueHunger(first, 27_000L)
                        .accrueHunger(second, 27_000L)));
        state = KitchenFoodFixture.relocateDepotFood(state, settlement.id());
        state = ResidentMealProcess.reduceStarted(state, first,
                ResidentMealProcess.selectSourceAtYield(state, first, 27_000L).orElseThrow());
        state = ResidentMealProcess.reduceStarted(state, second,
                ResidentMealProcess.selectSourceAtYield(state, second, 27_001L).orElseThrow());
        if (hot) for (SubjectId resident : List.of(first, second)) {
            AmbientActorLease lease = AmbientActorProcess.nextLease(state, resident, new SimInstant(27_001L));
            state = AmbientLeaseStateProcess.prepare(state, lease);
            state = ModeledActorBodyFacts.present(state, resident);
            state = AmbientLeaseStateProcess.transition(state, resident, AmbientLeaseStatus.HOT);
        }
        return new HotVisitors(state, first, second);
    }

}
