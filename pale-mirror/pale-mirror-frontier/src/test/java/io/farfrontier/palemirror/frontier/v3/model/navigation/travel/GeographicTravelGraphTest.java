package io.farfrontier.palemirror.frontier.v3.model.navigation.travel;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GeographicTravelGraphTest {
    private static GeographicTravelGraph graph(boolean complete) {
        var builder = new GeographicTravelGraph.Builder("world/generator/profile/revision", List.of(
                vertex(0, 0, 0), vertex(1, 32, 0), vertex(2, 64, 0), vertex(3, 0, 32), vertex(4, 128, 128)), List.of(
                new GeographicTravelGraph.Arc(0, 1, 32), new GeographicTravelGraph.Arc(1, 2, 32),
                new GeographicTravelGraph.Arc(0, 3, 160)), complete);
        while (!builder.finished()) builder.advance(3, () -> true);
        return builder.result();
    }
    private static GeographicTravelGraph.GoalField field(GeographicTravelGraph graph, List<Integer> goals) {
        var search = graph.prepareGoals(goals);
        assertEquals(0, search.advance(3, () -> false), "closed compute grant cannot run the library traversal");
        while (!search.finished()) assertTrue(search.advance(2, () -> true) <= 2);
        return search.result();
    }
    private static GeographicTravelGraph.Vertex vertex(int id, double x, double z) {
        return new GeographicTravelGraph.Vertex(id, new TravelCorridor.Point(x, 70, z));
    }
    @Test void onePreparedFieldServesDifferentStartsAndChoosesTheCheapestOfAllGoals() {
        var graph = graph(true); var field = field(graph, List.of(2, 3));
        var result = field.from(0);
        assertEquals(GeographicTravelGraph.Status.READY, result.status());
        var path = result.corridor().orElseThrow();
        assertEquals(List.of(new TravelCorridor.Point(0, 70, 0), new TravelCorridor.Point(32, 70, 0), new TravelCorridor.Point(64, 70, 0)), path.points());
        assertEquals(64, path.totalCost());
        assertEquals(32, field.from(1).corridor().orElseThrow().totalCost());
        assertEquals(0, field.from(2).corridor().orElseThrow().totalCost());
        assertEquals(GeographicTravelGraph.Status.NO_FORECAST_ROUTE, field.from(4).status());
        // Sharing a weak component is not proof that a directed return is possible.
        assertEquals(GeographicTravelGraph.Status.NO_FORECAST_ROUTE, field(graph, List.of(0)).from(2).status());
    }
    @Test void advisoryMaskCanChooseADetourWithoutChangingTheUnmaskedKnowledge() {
        var builder = new GeographicTravelGraph.Builder("test:geography", List.of(vertex(0, 0, 0), vertex(1, 10, 0), vertex(2, 0, 10), vertex(3, 10, 10)),
                List.of(new GeographicTravelGraph.Arc(0, 1, 1), new GeographicTravelGraph.Arc(1, 3, 1),
                        new GeographicTravelGraph.Arc(0, 2, 5), new GeographicTravelGraph.Arc(2, 3, 5)), true);
        while (!builder.finished()) builder.advance(4, () -> true);
        var graph = builder.result(); var normal = field(graph, List.of(3));
        var search = graph.prepareGoals(List.of(3), Set.of(new io.farfrontier.palemirror.frontier.v3.model.WorldBounds(4, -1, 3, 3)));
        while (!search.finished()) search.advance(2, () -> true);
        assertEquals(10, search.result().from(0).corridor().orElseThrow().totalCost());
        assertEquals(2, normal.from(0).corridor().orElseThrow().totalCost(), "advisory local refinement cannot mutate shared geography");
    }
    @Test void aPreviouslyRefusedAlternativeMakesACrossingWorthSurveying() {
        var builder = new GeographicTravelGraph.Builder("forecast", List.of(vertex(0, 0, 0), vertex(1, 32, 0), vertex(2, 16, 16)),
                List.of(new GeographicTravelGraph.Arc(0, 1, 32), new GeographicTravelGraph.Arc(0, 2, 23),
                        new GeographicTravelGraph.Arc(2, 1, 23)), true);
        while (!builder.finished()) builder.advance(2, () -> true);
        var graph = builder.result();
        assertTrue(graph.hasLocalBypass(0, 1, Set.of()));
        assertFalse(graph.hasLocalBypass(0, 1, Set.of(GeographicTravelGraph.arcKey(1, 2))));
    }
    @Test void rejectedWetArcRemainsExcludedWhenTheAdvisoryMaskIsEmpty() {
        var graph=graph(true);
        var search=graph.prepareGoals(List.of(2,3),Set.of(),Set.of(GeographicTravelGraph.arcKey(1,0)));
        while (!search.finished()) search.advance(2,()->true);
        assertEquals(160,search.result().from(0).corridor().orElseThrow().totalCost());
        var blocked=graph.prepareGoals(List.of(2),Set.of(),Set.of(GeographicTravelGraph.arcKey(0,1)));
        while (!blocked.finished()) blocked.advance(2,()->true);
        assertEquals(GeographicTravelGraph.Status.NO_FORECAST_ROUTE,blocked.result().from(0).status());
    }
    @Test void missingCoverageCannotBecomeAFalseTerminalDisconnection() {
        assertEquals(GeographicTravelGraph.Status.MISSING_GEOGRAPHY, field(graph(false), List.of(2)).from(4).status());
        assertEquals(GeographicTravelGraph.Status.MISSING_GEOGRAPHY, field(graph(true), List.of(2, 99)).from(4).status());
        assertEquals(GeographicTravelGraph.Status.MISSING_GEOGRAPHY, field(graph(true), List.of(2)).from(99).status());
        assertEquals(GeographicTravelGraph.Status.READY, field(graph(false), List.of(2)).from(0).status());
    }
}
