package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class KnownRouteJoiningTest {
    @Test void multiContactPreparationSurvivesSelectionButNotNewObstructionsOrWorldReplacement() throws Exception {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:field-departure"), 41L));
        var knowledge = KnownPedestrianRouteKnowledge.forFrontier(state);
        var start = SurfaceAnchor.at(0, 63, 0);
        var near = start.offset(3, 0, 0);
        var far = start.offset(14, 0, 0);
        var request = knowledge.routeToAnyRequest(start, List.of(far, near), PedestrianRouteExtent.ACTIVITY_SEGMENT);
        var actor = state.bootstrap().settlements().getFirst().residents().getFirst().id();
        var order = new MovementOrder(new SubjectId("work:field"), actor, 1, 1, List.of(near),
                TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION);
        try (var planner = new CooperativePedestrianPlanner(); var binding = PedestrianRoutePlanning.bind(planner)) {
            var result = PedestrianRoutePlanning.query(request);
            for (int slice = 0; slice < 64 && result.status() == PedestrianRouteResult.Status.PLANNING; slice++) {
                planner.advance(HierarchicalPedestrianSearch.MIN_SLICE_WORK * 2);
                result = PedestrianRoutePlanning.query(request);
            }
            assertEquals(Optional.of(near), result.destination(), result::reason);
            var movement = PedestrianRoutePlanning.prepare(planner.readView(), () -> knowledge.plannedSegment(start, order));
            assertEquals(result.route(), movement.observation().result());
            assertTrue(movement.demands().isEmpty(), "selection must not cause a second single-contact search");
            var blocked = knowledge.withTaskExclusions(Set.of(result.route().get(1)));
            assertTrue(blocked.preparedSegment(start, order, cells -> true).isEmpty());
            assertTrue(knowledge.preparedSegment(start, order, cells -> false).isEmpty());
            assertTrue(knowledge.preparedSegment(start.offset(0, 0, 1), order, cells -> true).isEmpty());
        }
        try (var next = new CooperativePedestrianPlanner(); var binding = PedestrianRoutePlanning.bind(next)) {
            assertTrue(knowledge.preparedSegment(start, order, cells -> true).isEmpty());
        }
    }
    @Test void longAcceptedItineraryRefinesWindowsAndKeepsItsFinalSemanticGoal() throws Exception {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:long-join"), 41L,
                FrontierRulesets.installed("frontier-v3-ranged-guards-r34")));
        var knowledge = KnownPedestrianRouteKnowledge.forFrontier(state);
        var start = SurfaceAnchor.at(-1900, 63, -1900);
        var proof = new PedestrianPathProof(start, List.of(new PedestrianPathProof.Run(1, 0, 0, 3800),
                new PedestrianPathProof.Run(0, 0, 1, 2200)));
        var actor = state.bootstrap().settlements().getFirst().residents().getFirst().id();
        var order = new MovementOrder(actor, actor, 2, 3, List.of(proof.destination()),
                TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION);
        List<SurfaceAnchor> first;
        try (var planner = new CooperativePedestrianPlanner(); var binding = PedestrianRoutePlanning.bind(planner)) {
            first = KnownRouteJoining.segment(knowledge, start, order, proof);
            assertEquals(TimedKnownRoute.MAX_SURFACES, first.size());
            assertNotEquals(proof.destination(), first.getLast(), "a segment is not final arrival");
            var last = KnownRouteJoining.segment(knowledge, first.getLast(), order, proof);
            assertEquals(first.getLast(), last.getFirst());
            assertEquals(proof.destination(), last.getLast());
            assertEquals(0, (planner.pendingCount() + planner.deferredCount()), "retained valid geometry must not request another global search");
        }
        assertThrows(IllegalArgumentException.class, () -> KnownRouteJoining.segment(knowledge, start, order,
                new PedestrianPathProof(start, List.of(new PedestrianPathProof.Run(0, 0, 1, 3)))));
    }
    @Test void offRouteApproachJoinsItineraryButChangedTailStillUsesCurrentGeometry() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:route-join"), 41L));
        var knowledge = KnownPedestrianRouteKnowledge.forFrontier(state);
        var itinerary = java.util.stream.IntStream.rangeClosed(0, 30).mapToObj(x -> SurfaceAnchor.at(x, 63, 0)).toList();
        var start = SurfaceAnchor.at(0, 63, 8);
        var actor = state.bootstrap().settlements().getFirst().residents().getFirst().id();
        var order = new MovementOrder(actor, actor, 1L, 1L, List.of(itinerary.getLast()),
                TraversalCapability.PEDESTRIAN, MovementOrder.ArrivalPolicy.EXACT_STATION);
        var route = KnownRouteJoining.path(knowledge, start, order, itinerary, true);
        assertEquals(start, route.getFirst()); assertEquals(itinerary.getLast(), route.getLast());
        assertTrue(route.contains(itinerary.get(10)), "off-route departure must join before the distant goal");
        assertEquals(route.size(), new HashSet<>(route).size(), "joining cannot introduce an approach/tail loop");
        var blocked = itinerary.get(15);
        var changed = knowledge.withTaskExclusions(Set.of(blocked));
        var detour = KnownRouteJoining.path(changed, start, order, itinerary, true);
        assertFalse(detour.contains(blocked)); assertEquals(order.legalStations().getFirst(), detour.getLast());
        changed.requireRoute(detour);
        var retainedDetour = KnownRouteJoining.segment(changed, start, order, PedestrianPathProof.from(itinerary));
        assertFalse(retainedDetour.contains(blocked));
        changed.requireRoute(retainedDetour);
        var unavailable = knowledge.withTaskExclusions(Set.of(itinerary.getLast()));
        assertThrows(KnownPedestrianNavigation.RouteUnavailable.class,
                () -> KnownRouteJoining.path(unavailable, start, order, itinerary, true));
    }
}
