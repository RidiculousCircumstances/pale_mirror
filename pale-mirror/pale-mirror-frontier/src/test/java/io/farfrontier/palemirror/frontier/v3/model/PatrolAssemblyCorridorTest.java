package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PatrolAssemblyCorridorTest {
    @Test
    void compilesDistinctResidentIngressesThroughTheNamedHallPortAndFirstRouteEdge() {
        FrontierWorldState state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:patrol-ingress"), 41L));
        Settlement settlement = state.bootstrap().settlements().getFirst();
        List<ResidentProfile> candidates = FrontierWorldStateSupport.availableRouteResidents(state, settlement.id(), HumanCapability.SECURITY);
        RouteUnitManifest unit = RouteUnitManifest.patrol(new SubjectId("task:patrol-ingress"), candidates.getFirst().id(), List.of(candidates.get(1).id()));

        var staged = DeclaredRouteFixtures.stagedPatrol(state, settlement, unit.ownerId(), unit.leaderId(), candidates.get(1).id());
        state = staged.state();
        PatrolAssembly assembly = PatrolAssemblyCorridor.compile(state, unit.ownerId(), settlement, unit);
        TraversalTopology route = state.routeTopology().settlementTraversalTopology(state.bootstrap(), settlement.id());
        PatrolAssembly.Member leader = assembly.members().get(unit.leaderId());
        SubjectId scoutId = unit.memberIds().stream().filter(id -> !id.equals(unit.leaderId())).findFirst().orElseThrow();
        PatrolAssembly.Member scout = assembly.members().get(scoutId);

        assertEquals(route.linearCorridorSurfaces().get(1), leader.corridor().getLast());
        assertEquals(route.linearCorridorSurfaces().getFirst(), scout.corridor().getLast());
        assertTrue(leader.topology().edges().stream().allMatch(edge -> edge.grade() <= 1 && edge.clearance() >= 2),
                "the compiler retains only declared pedestrian edges; it does not infer a bypass through terrain");
        assertTrue(completes(assembly));
        var search = new PatrolAssemblyPreparation(state, unit.ownerId(), settlement, route);
        var foreign = RouteUnitManifest.patrol(new SubjectId("task:foreign-patrol"), unit.leaderId(), List.of(scoutId));
        assertThrows(IllegalArgumentException.class, () -> search.pair(foreign),
                "another task cannot borrow this preparation's declared unit scope");
        var fragmented = search.pair(unit);
        var ingress = SettlementResidentIngressPlan.compile(state.bootstrap().bounds(), state.bootstrap().terrain(), settlement,
                SettlementBeds.declaredCapacity(settlement)).topology();
        long bound = 64L * (ingress.nodes().size() + ingress.edges().size() + route.nodes().size() + 1);
        java.util.Optional<PatrolAssemblyPreparation.Outcome> result = java.util.Optional.empty();
        for (long turn = 0; turn < bound && result.isEmpty(); turn++) result = fragmented.advance(1);
        assertTrue(result.isPresent(), "every unfinished search has a finite graph/cursor continuation");
        assertEquals(assembly, result.orElseThrow().selected().orElseThrow().assembly(),
                "yielding at every work unit cannot change the selected ingress or invent a negative answer");
        var next = PatrolAssemblyCorridor.compile(state, foreign.ownerId(), settlement, foreign, route);
        assertEquals(assembly.bodies(), next.bodies());
        assertTrue(next.members().values().stream().allMatch(member -> member.topology().provenance().equals(foreign.ownerId())),
                "a shared completed street graph grants no previous task's unit or corridor provenance");
    }

    @Test
    void retainsAnAlreadyBlockedFirstInspectionEdgeForThePatrolConflictOwner() {
        FrontierWorldState initial = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:patrol-ingress-blocked"), 41L));
        Settlement settlement = initial.bootstrap().settlements().getFirst();
        TraversalTopology route = initial.routeTopology().settlementTraversalTopology(initial.bootstrap(), settlement.id());
        TraversalEdgeId edge = route.edges().getFirst().id();
        FrontierWorldState blocked = initial.withRouteTopology(new RouteTopology(initial.routeTopology().replacementRoutes(),
                java.util.Map.of(settlement.id(), java.util.Map.of(edge, TraversalAvailability.BLOCKED))));
        List<ResidentProfile> candidates = FrontierWorldStateSupport.availableRouteResidents(blocked, settlement.id(), HumanCapability.SECURITY);
        RouteUnitManifest unit = RouteUnitManifest.patrol(new SubjectId("task:patrol-ingress-blocked"), candidates.getFirst().id(), List.of(candidates.get(1).id()));

        var staged = DeclaredRouteFixtures.stagedPatrol(blocked, settlement, unit.ownerId(), unit.leaderId(), candidates.get(1).id());
        blocked = staged.state();
        PatrolAssembly assembly = PatrolAssemblyCorridor.compile(blocked, unit.ownerId(), settlement, unit);
        assertEquals(TraversalAvailability.BLOCKED, assembly.members().get(unit.leaderId()).topology().edges().getLast().availability());
    }

    private static boolean completes(PatrolAssembly initial) {
        PatrolAssembly current = initial;
        for (int moves = 0; moves < 256 && !current.complete(); moves++) {
            List<SubjectId> safe = current.safeAdvances();
            if (safe.isEmpty()) return false;
            current = current.advanceOne(safe.getFirst());
        }
        return current.complete();
    }
}
