package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GuardRoutePatrolRecoveryTest {
    @Test void roadsideApproachesEndAtDistinctFormationCellsIncludingAlreadyArrivedBodies() {
        var bootstrap = FrontierBootstrapper.create(new WorldId("frontier:patrol-roadside"), 41L);
        var home = bootstrap.settlements().getFirst(); var id = new SubjectId("route-inspection:roadside");
        var people = OwnedActorDeclaration.of(bootstrap).values().stream()
                .filter(value -> value.settlementId().equals(home.id()) && value.profile().isPresent())
                .sorted(Comparator.comparing(OwnedActorDeclaration::id)).limit(2).toList();
        var scout = people.getFirst(); var leader = people.getLast();
        var entry = SettlementAccessPort.forHall(home.structures().stream().filter(value -> value.kind() == StructureKind.HALL).findFirst().orElseThrow()).routeSurface();
        var route = TraversalTopology.corridor(new TraversalTopologyId("topology:roadside"), 1, home.id(), TraversalKind.PEDESTRIAN,
                Set.of(TraversalCapability.PEDESTRIAN), List.of(entry, entry.offset(1, 0, 0), entry.offset(2, 0, 0)));
        var unit = RouteUnitManifest.patrol(id, leader.id(), List.of(scout.id()));
        for (boolean alreadyArrived : List.of(false, true)) {
            var leaderPath = alreadyArrived ? List.of(entry.offset(1, 0, 0)) : List.of(entry.offset(2, 0, 0), entry.offset(1, 0, 0));
            var scoutPath = alreadyArrived ? List.of(entry) : List.of(entry.offset(3, 0, 0), entry.offset(3, 0, 1), entry.offset(2, 0, 1),
                    entry.offset(1, 0, 1), entry.offset(0, 0, 1), entry);
            var current = Map.of(leader.id(), new PatrolAssemblyPreparation.Person(leader.profile().orElseThrow(),
                        leader.initialLocation().withBody(leaderPath.getFirst().standingBody())),
                    scout.id(), new PatrolAssemblyPreparation.Person(scout.profile().orElseThrow(), scout.initialLocation().withBody(scoutPath.getFirst().standingBody())));
            var work = PatrolAssemblyPreparation.forFormation(bootstrap, id, home, route, current, unit, Map.of(leader.id(), leaderPath, scout.id(), scoutPath)).pair(unit);
            Optional<PatrolAssemblyPreparation.Outcome> outcome = Optional.empty();
            for (int slice = 0; slice < 100 && outcome.isEmpty(); slice++) outcome = work.advance(16);
            var task = new StrategicTask(id, new SubjectId("objective:roadside"), home.id(), StrategicTaskKind.PATROL_OBSTRUCTED_ROUTE,
                    Optional.empty(), List.of(StrategicTaskRequirement.AVAILABLE_GUARD), List.of(), StrategicTaskStatus.PENDING);
            var patrol = RoutePatrol.selected(task, home, outcome.orElseThrow().selected().orElseThrow(), route);
            for (int step = 0; step < 10 && patrol.status() == RoutePatrolStatus.ASSEMBLING; step++) {
                assertFalse(patrol.safeAdvances().isEmpty()); patrol = patrol.advance(patrol.safeAdvances().getFirst());
            }
            assertEquals(RoutePatrolStatus.EN_ROUTE, patrol.status());
            assertEquals(Map.of(leader.id(), entry.offset(1, 0, 0).standingBody(), scout.id(), entry.standingBody()), patrol.assembly().bodies());
        }
    }
    @Test void aLexicallyEarlierScoutCannotParkAcrossTheLeadersRemainingApproach() {
        var bootstrap = FrontierBootstrapper.create(new WorldId("frontier:patrol-port-order"), 41L);
        var home = bootstrap.settlements().getFirst(); var id = new SubjectId("route-inspection:port-order");
        var declarations = OwnedActorDeclaration.of(bootstrap).values().stream()
                .filter(value -> value.settlementId().equals(home.id()) && value.profile().isPresent())
                .sorted(Comparator.comparing(OwnedActorDeclaration::id)).limit(2).toList();
        var scout = declarations.getFirst(); var leader = declarations.getLast();
        var entry = SettlementAccessPort.forHall(home.structures().stream().filter(value -> value.kind() == StructureKind.HALL).findFirst().orElseThrow()).routeSurface();
        var leaderPath = List.of(entry.offset(2, 0, 0), entry.offset(1, 0, 0), entry);
        var scoutPath = List.of(entry.offset(-2, 0, 0), entry.offset(-1, 0, 0), entry);
        var people = Map.of(leader.id(), new PatrolAssemblyPreparation.Person(leader.profile().orElseThrow(),
                    leader.initialLocation().withBody(leaderPath.getFirst().standingBody())),
                scout.id(), new PatrolAssemblyPreparation.Person(scout.profile().orElseThrow(), scout.initialLocation().withBody(scoutPath.getFirst().standingBody())));
        var route = TraversalTopology.corridor(new TraversalTopologyId("topology:port-order"), 1, home.id(), TraversalKind.PEDESTRIAN,
                Set.of(TraversalCapability.PEDESTRIAN), List.of(entry, entry.offset(0, 0, 1), entry.offset(0, 0, 2)));
        var unit = RouteUnitManifest.patrol(id, leader.id(), List.of(scout.id()));
        var work = new PatrolAssemblyPreparation(bootstrap, id, home, route, people, Map.of(leader.id(), leaderPath, scout.id(), scoutPath)).pair(unit);
        Optional<PatrolAssemblyPreparation.Outcome> outcome = Optional.empty();
        for (int slice = 0; slice < 100 && outcome.isEmpty(); slice++) outcome = work.advance(16);
        assertTrue(outcome.isPresent());
        assertTrue(outcome.orElseThrow().selected().isPresent(), "a legal converging approach must not depend on actor ID order");
        var task = new StrategicTask(id, new SubjectId("objective:port-order"), home.id(), StrategicTaskKind.PATROL_OBSTRUCTED_ROUTE,
                Optional.empty(), List.of(StrategicTaskRequirement.AVAILABLE_GUARD), List.of(), StrategicTaskStatus.PENDING);
        var patrol = RoutePatrol.selected(task, home, outcome.orElseThrow().selected().orElseThrow(), route);
        for (int step = 0; step < 10 && patrol.status() == RoutePatrolStatus.ASSEMBLING; step++) {
            assertFalse(patrol.safeAdvances().isEmpty(), "admitted approaches must keep progressing at the shared port");
            patrol = patrol.advance(patrol.safeAdvances().getFirst());
            assertEquals(2, patrol.assembly().bodies().values().stream().distinct().count());
        }
        assertEquals(RoutePatrolStatus.EN_ROUTE, patrol.status());
    }
    private GuardRoutePatrol group() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:owned-patrol-recovery"), 41L));
        var home = state.bootstrap().settlements().getFirst(); var id = new SubjectId("route-inspection:component-1");
        var declarations = OwnedActorDeclaration.of(state.bootstrap()).values().stream()
                .filter(value -> value.settlementId().equals(home.id()) && value.profile().isPresent()).sorted(Comparator.comparing(OwnedActorDeclaration::id)).limit(2).toList();
        var port = SettlementAccessPort.forHall(home.structures().stream().filter(value -> value.kind() == StructureKind.HALL).findFirst().orElseThrow());
        var people = new LinkedHashMap<SubjectId, PatrolAssemblyPreparation.Person>();
        var first = declarations.getFirst(); var second = declarations.getLast();
        people.put(first.id(), new PatrolAssemblyPreparation.Person(first.profile().orElseThrow(), first.initialLocation().withBody(port.routeSurface().standingBody())));
        people.put(second.id(), new PatrolAssemblyPreparation.Person(second.profile().orElseThrow(), second.initialLocation().withBody(port.assemblySurface().standingBody())));
        var unit = RouteUnitManifest.patrol(id, first.id(), List.of(second.id()));
        var route = state.routeTopology().settlementTraversalTopology(state.bootstrap(), home.id());
        var preparation = new PatrolAssemblyPreparation(state.bootstrap(), id, home, route, people).pair(unit);
        Optional<PatrolAssemblyPreparation.Outcome> outcome = Optional.empty();
        for (int slice = 0; slice < 10000 && outcome.isEmpty(); slice++) outcome = preparation.advance(256);
        assertTrue(outcome.isPresent(), "bounded explicit-body assembly must finish");
        var task = new StrategicTask(id, new SubjectId("objective:component-inspection"), home.id(), StrategicTaskKind.PATROL_OBSTRUCTED_ROUTE,
                Optional.empty(), List.of(StrategicTaskRequirement.AVAILABLE_GUARD), List.of(), StrategicTaskStatus.PENDING);
        var patrol = RoutePatrol.selected(task, home, outcome.orElseThrow().selected().orElseThrow(), route);
        var owner = new CanonicalOwnerId(state.bootstrap().worldId(), CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, home.id());
        var cause = new GuardRoutePatrol.Cause(owner, id, patrol.inspectionRoute(), patrol.route().getLast(), 100);
        var executions = new LinkedHashMap<SubjectId, ActorExecutionId>();
        for (var actor : patrol.memberIds()) executions.put(actor, new ActorExecutionId(actor, ActorActivityKind.GUARD,
                new SubjectId("guard-duty:" + actor.value().replace(':', '-')), 1));
        return new GuardRoutePatrol(cause, patrol, executions, 1, GuardRoutePatrol.Mode.ACTIVE);
    }
    @Test void oneIncidentCannotBeConfirmedByANearbyWallOrAnUnassembledCohort() {
        var initial = group();
        assertThrows(IllegalArgumentException.class, () -> initial.ended(initial.patrol().confirm(initial.cause().surface())));
        assertFalse(initial.ended(initial.patrol().block(RoutePatrolBlockReason.PLAYER_OR_WORLD_OBSTRUCTION)).patrol().active());
        var formed = initial;
        for (int steps = 0; steps < 10000 && formed.patrol().status() == RoutePatrolStatus.ASSEMBLING; steps++) {
            var actor = formed.patrol().safeAdvances().getFirst();
            formed = formed.arrived(formed.revision(), actor, formed.patrol().assembly().members().get(actor).nextBody().supportingSurface());
        }
        assertEquals(RoutePatrolStatus.EN_ROUTE, formed.patrol().status());
        var exact = formed;
        var foreign = formed.patrol().route().stream().filter(point -> !point.equals(exact.cause().surface())).findFirst().orElseThrow();
        assertThrows(IllegalArgumentException.class, () -> exact.ended(exact.patrol().confirm(foreign)));
        var terminal = formed.ended(formed.patrol().confirm(formed.cause().surface()));
        assertEquals(RoutePatrolStatus.OBSTRUCTION_CONFIRMED, terminal.patrol().status());
        assertEquals(formed.members(), terminal.members());
    }
    @Test void oldOriginAndDuplicateArrivalCannotAdvanceTheExactGroup() {
        var group = group(); var actor = group.patrol().safeAdvances().getFirst();
        var origin = group.bodies().get(actor).supportingSurface();
        var target = group.patrol().assembly().members().get(actor).nextBody().supportingSurface();
        assertThrows(IllegalArgumentException.class, () -> group.arrived(group.revision(), actor, origin));
        var advanced = group.arrived(group.revision(), actor, target);
        assertThrows(IllegalArgumentException.class, () -> advanced.arrived(group.revision(), actor, target));
        for (var other : group.members().keySet()) if (!other.equals(actor)) assertEquals(group.bodies().get(other), advanced.bodies().get(other));
    }
    @Test void interruptionAndHydrationKeepTheSameCohortAndInspectionCursor() throws Exception {
        var original = group(); var actor = original.patrol().safeAdvances().getFirst();
        var target = original.patrol().assembly().members().get(actor).nextBody().supportingSurface();
        var progressed = original.arrived(original.revision(), actor, target); var paused = progressed.mode(GuardRoutePatrol.Mode.PAUSED);
        var bytes = new ByteArrayOutputStream(); GuardRoutePatrolCodec.mission(new DataOutputStream(bytes), paused);
        var recovered = GuardRoutePatrolCodec.mission(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
        assertEquals(paused, recovered);
        assertThrows(IllegalArgumentException.class, () -> recovered.arrived(recovered.revision(), actor, target));
        var resumed = recovered.mode(GuardRoutePatrol.Mode.REJOINING).mode(GuardRoutePatrol.Mode.ACTIVE);
        assertEquals(progressed.patrol(), resumed.patrol()); assertEquals(progressed.members(), resumed.members());
        assertEquals(progressed.cause(), resumed.cause());
    }
    @Test void aStillMissingSurfaceIsOneIncidentButRestorationAllowsANewLoss() {
        var group = group(); var cause = group.cause(); var initial = GuardRoutePatrolState.fresh(cause.owner());
        var seen = initial.observed(cause.route(), cause.surface(), true, 100);
        var again = seen.observed(cause.route(), cause.surface(), true, 200);
        assertEquals(seen, again);
        var restored = again.observed(cause.route(), cause.surface(), false, 300);
        assertTrue(restored.pending().isEmpty());
        var lostAgain = restored.observed(cause.route(), cause.surface(), true, 400);
        assertNotEquals(seen.pending().orElseThrow().id(), lostAgain.pending().orElseThrow().id());
        assertTrue(lostAgain.sequence() > seen.sequence());
    }
}
