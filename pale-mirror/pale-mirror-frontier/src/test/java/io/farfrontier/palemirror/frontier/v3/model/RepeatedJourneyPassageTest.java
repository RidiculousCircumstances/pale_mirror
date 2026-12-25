package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSpatialPlan;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RepeatedJourneyPassageTest {
    @Test void manyContainersInOneFacilityDoNotExhaustTheJourneyFacilityBound() {
        var geometry = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:repeated-facility"), 139L,
                FrontierRulesets.installed("frontier-v3-ranged-guards-r34")));
        var home = geometry.bootstrap().settlements().get(1);
        var facility = home.structures().stream().filter(value -> value.kind() == StructureKind.TEXTILE_WORKSHOP).findFirst().orElseThrow();
        var passage = new KnownPedestrianRouteKnowledge.SettlementPassage(home.id(),
                new KnownPedestrianRouteKnowledge.Passage(facility, KnownPedestrianRouteKnowledge.Passage.Reach.STATIONS));
        var expected = KnownPedestrianRouteKnowledge.forJourney(geometry, List.of(passage));
        var actual = KnownPedestrianRouteKnowledge.forJourney(geometry, Collections.nCopies(SettlementLayout.MAX_PLOTS * 2 + 1, passage));
        var floors = BuildingSpatialPlan.of(facility).authoredFloors();
        assertFalse(floors.isEmpty());
        for (var floor : floors) assertEquals(expected.clearStation(floor), actual.clearStation(floor), "repeating a facility neither removes nor broadens its access");
    }
}
