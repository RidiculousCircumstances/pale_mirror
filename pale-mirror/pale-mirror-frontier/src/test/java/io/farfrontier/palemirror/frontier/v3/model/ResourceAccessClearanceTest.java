package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.process.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ResourceAccessClearanceTest {
    @Test void upperStorageExitUsesTheActualResidentEnvelopeBesidePartialShapesAcrossRecovery() throws Exception {
        var initial = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:profiled-storage-exit"), 41));
        var home = initial.bootstrap().settlements().getFirst();
        var actor = home.residents().getFirst().id();
        int x = initial.bootstrap().bounds().minX() + 16, z = initial.bootstrap().bounds().minZ() + 16;
        var start = SurfaceAnchor.at(x, initial.bootstrap().terrain().supportYAt(x, z), z);
        var exit = start.offset(2, 0, 0);
        var id = new SubjectId("container:upper-clearance-fixture");
        var endpoint = new ShipmentEndpoint.Storage(home.id(), id, start.offset(0, 5, 0), Optional.empty(), start);
        var state = new ResourceStorageDeclared(ContainerRecord.storage(id, home.id(), 27, StorageBlockKind.RACK,
                new ResourceStoragePolicy(endpoint, ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE)),
                start.support().offset(0, 6, 0)).apply(initial, home.id());
        // A narrow strip along this partial floor blocks centred contacts,
        // but a resident fits along its edge, as at the live stair/furniture.
        var post = new NavigationCell(new NavigationShape(List.of(
                new NavigationShape.Box(0, 0, 0, 1, 1, .25))), true);
        var floor = new NavigationCell(new NavigationShape(List.of(
                new NavigationShape.Box(0, 0, 0, 1, .5, 1))), true);
        var observations = new HashMap<BlockPosition, NavigationObservation>();
        for (int dx = -5; dx <= 5; dx++) for (int dz = -5; dz <= 5; dz++) {
            observations.put(start.support().offset(dx, 0, dz), NavigationObservation.known(floor));
            observations.put(start.support().offset(dx, 1, dz), NavigationObservation.known(
                    NavigationCell.AIR));
            observations.put(start.support().offset(dx, 2, dz), NavigationObservation.known(NavigationCell.AIR));
        }
        for (int dx = -5; dx <= 5; dx++) {
            observations.put(start.support().offset(dx, 1, 0), NavigationObservation.known(post));
            observations.put(start.support().offset(dx, 2, 0), NavigationObservation.known(post));
        }
        state = new NavigationGeometryObserved(state.navigationGeometry().revision(), observations).apply(state, NavigationGeometryObserved.OWNER);
        var codec = new FrontierWorldStateCodec();
        for (var current : List.of(state, codec.decode(codec.encode(state)))) {
            var point = ServiceBoundaryComposition.declaration(current, id);
            assertTrue(point.boundary().occupied(start.standingBody()));
            assertTrue(point.boundary().cleared(exit.standingBody()));
            assertFalse(ServiceClearanceTargets.exits(point.boundary(), start,
                    ServiceBoundaryComposition.knowledge(current, point.identity()), Set.of()).contains(exit),
                    "unbound terrain reproduces the lost partial-shape exit");
            assertTrue(KnownServiceExitNavigation.supportedExitStations(current, home.id(), id, actor, start).contains(exit),
                    "HOT target selection must retain a supported resident-sized exit");
            var profiled = ServiceBoundaryComposition.knowledge(current, point.identity()).forActor(current, actor);
            var region = ServiceClearanceTargets.egressRegion(point.boundary(), profiled);
            assertTrue(region.contains(exit));
            assertSame(region, ServiceClearanceTargets.egressRegion(new ServiceAccessBoundary(point.boundary().occupiedSurfaces()), profiled),
                    "unchanged native exit polls reuse only immutable geometry facts");
            assertFalse(ServiceClearanceTargets.exits(point.boundary(), start, profiled, Set.of(exit)).contains(exit),
                    "fresh claims are applied after deriving the region");
            assertFalse(ServiceClearanceTargets.egressRegion(new ServiceAccessBoundary(Set.of(exit)), profiled).contains(exit),
                    "a different service boundary cannot borrow the old exit region");
            assertTrue(KnownServiceExitNavigation.exitStations(current, home.id(), id, actor, start).contains(exit),
                    "COLD selection uses the same body envelope");
            var blocked = current.recordPhysicalDelta(new PhysicalDelta(exit.support().offset(0, 1, 0),
                    PhysicalDeltaKind.UNKNOWN_SCAR, Optional.empty(), Optional.empty(), "test:exit-unknown"));
            assertFalse(KnownServiceExitNavigation.supportedExitStations(blocked, home.id(), id, actor, start).contains(exit),
                    "body profiling cannot invent missing physical clearance");
            assertThrows(NullPointerException.class, () -> KnownServiceExitNavigation.supportedExitStations(
                    current, home.id(), id, new SubjectId("resident:missing"), start));
        }
    }

    @Test void confirmationCreatesOnlyAGoalAndMovementOwnsPendingPlanningAcrossRecovery() throws Exception {
        var initial = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:clearance-planning"), 41));
        var home = initial.bootstrap().settlements().getFirst();
        var depot = FrontierWorldState.depotId(home.id());
        var actor = home.residents().getFirst().id();
        var point = ServiceBoundaryComposition.geometry(initial,
                ServiceBoundaryComposition.declaration(initial, depot).identity());
        var execution = initial.actorExecutions().next(actor, ActorActivityKind.PRESENCE, actor);
        var state = ActorExecutionComposition.LIFECYCLE.prepareVacant(initial, execution)
                .commit(initial, FrontierWorldStateUpdate.begin()).withActorBody(actor, point.station().standingBody());
        ActorMovement movement;
        try (var binding = PedestrianRoutePlanning.bind((g, from, to) -> {
            throw new AssertionError("resource confirmation cannot search routes");
        })) {
            movement = ResourceAccessClearance.select(state, depot, execution, 3L).orElseThrow();
            assertEquals(execution, movement.executionId());
            state = ActorMovementProcess.reduceStarted(state, actor, new ActorMovementStarted(movement));
        }
        var waits = new PedestrianPlanningWakeIndex();
        try (var binding = PedestrianRoutePlanning.bind((g, from, to) ->
                new PedestrianRouteResult(PedestrianRouteResult.Status.PLANNING,
                    List.of(), 1, 1, "pending"));
             var continuation = PedestrianPlanningContinuations.bind(waits)) {
            var action = ActorMovementProcess.progress(movement, 4L);
            var events = FrontierWorldRuntimeDefinition.planScheduled(state, action);
            assertEquals(1, events.size());
            var retry = assertInstanceOf(ScheduleEffect.Rescheduled.class,
                    events.getFirst().payload());
            assertEquals(1, waits.waitingCount());
            assertEquals(movement, state.actorMovements().get(actor));
            assertEquals(point.station().standingBody(), state.actorLocations().get(actor).body());
            waits.remove(action.id());
            var codec = new FrontierWorldStateCodec();
            var recovered = codec.decode(codec.encode(state));
            FrontierWorldProcessCatalog.restorePlanningWaits(FrontierWorldRuntimeDefinition.processRegistry(), recovered,
                    new FrontierExecutionView(initial.bootstrap().worldId(), new Revision(0), new SimInstant(4),
                            List.of(retry.replacement())));
            assertEquals(1, waits.waitingCount());
            assertEquals(execution, recovered.actorMovements().get(actor).executionId());
        }
    }
    @Test void occupiedExitRetainsCallerMovementInsteadOfPretendingThatServiceSpaceWasCleared() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:clearance-obligation"), 41));
        var home = new SubjectId("settlement:1"); var depot = FrontierWorldState.depotId(home);
        var point = ServiceBoundaryComposition.geometry(state,
                ServiceBoundaryComposition.declaration(state, depot).identity());
        var actors = state.humanPopulation().residents().values().stream().filter(r -> r.settlementId().equals(home))
                .map(ResidentProfile::id).sorted().toList();
        var actor = actors.getFirst();
        var execution = state.actorExecutions().next(actor, ActorActivityKind.PRESENCE, actor);
        state = ActorExecutionComposition.LIFECYCLE.prepareVacant(state, execution).commit(state, FrontierWorldStateUpdate.begin());
        var positions = new LinkedHashMap<>(state.actorLocations());
        positions.put(actor, positions.get(actor).withBody(point.station().standingBody()));
        state = state.withChanges(FrontierWorldStateUpdate.begin().actorLocations(positions));
        var exits = KnownServiceExitNavigation.supportedExitStations(state, home, depot, actor, point.station());
        assertFalse(exits.isEmpty()); assertTrue(exits.size() < actors.size());
        for (int i = 0; i < exits.size(); i++) positions.put(actors.get(i + 1), positions.get(actors.get(i + 1)).withBody(exits.get(i).standingBody()));
        var blocked = state.withChanges(FrontierWorldStateUpdate.begin().actorLocations(positions));
        var movement = ResourceAccessClearance.select(blocked, depot, execution, 3).orElseThrow();
        assertEquals(execution, movement.executionId());
        assertThrows(KnownPedestrianNavigation.RouteUnavailable.class, () -> new ServiceExitMovementProvider().route(blocked, movement, point.station()));
        var free = actors.get(1); positions.put(free, positions.get(free).withBody(exits.getFirst().offset(12, 0, 12).standingBody()));
        var released = blocked.withChanges(FrontierWorldStateUpdate.begin().actorLocations(positions));
        assertFalse(new ServiceExitMovementProvider().route(released, movement, point.station()).isEmpty(), "same retained goal can continue after a place is freed");
        positions.put(actor, positions.get(actor).withBody(exits.getFirst().standingBody()));
        var cleared = released.withChanges(FrontierWorldStateUpdate.begin().actorLocations(positions));
        assertTrue(ResourceAccessClearance.select(cleared, depot, execution, 4).isEmpty(), "only actual spatial clearance has no remaining movement obligation");
    }
}
