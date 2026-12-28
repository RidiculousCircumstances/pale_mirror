package io.farfrontier.palemirror.frontier.v3.model.supply;

import static io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;

class ScheduleCrewTest {
    private static final LocalHaul.Point YARD = new LocalHaul.Point(0, 0, 0);

    private static ScheduleCrew crew(Map<String, List<Absence>> absences) {
        var bread = new SupplyPlanner.Process("bread", "bread", 1, Map.of("wheat", 3), 0, Map.of(), 0, 10, 10, 5, 10,
                Map.of("zoe", 50L, "adam", 40L, "mary", 30L));
        var plank = new SupplyPlanner.Process("plank", "plank", 4, Map.of("log", 1), 0, Map.of(), 0, 10, 10, 5, 10,
                Map.of("adam", 20L));
        var haul = new LocalHaul(YARD, Map.of("oven", YARD), Map.of(),
                Map.of("mary", new LocalHaul.Courier(YARD, 5, .2, 90), "guest", new LocalHaul.Courier(YARD, 0, .2, 70)),
                Map.of(), Map.of("stranger", 12L), List.of(), Map.of("mary", new LocalHaul.SourceOccupation("bread", 300, false)));
        return new ScheduleCrew(new Basis(List.of(bread, plank), Map.of(), Map.of(), Map.of("zoe", 100L, "adam", 100L, "mary", 60L),
                Map.of(), Map.of(), Map.of(), absences, Optional.empty(), Map.of(), Map.of(), Optional.empty(), Optional.of(haul)));
    }
    private static List<String> names(ScheduleCrew crew, int[] people) { return Arrays.stream(people).mapToObj(person -> crew.names[person]).toList(); }

    @Test void asksTheLeastVersatileFirstAndSettlesTiesByName() {
        var crew = crew(Map.of()); var bread = crew.producers("bread").getFirst();
        assertEquals(List.of("mary", "zoe", "adam"), names(crew, crew.staff(bread).people()));
        assertArrayEquals(new long[] {30, 50, 40}, crew.staff(bread).capacity());
        assertEquals(List.of("zoe", "adam"), names(crew, crew.staff(bread, Set.of("adam", "zoe")).people()));
        assertEquals(List.of(), crew.producers("cloth"));
    }
    @Test void carriersKeepTheOrderOfNamesAndTheSmallerOfTheirTwoBudgets() {
        var crew = crew(Map.of());
        assertEquals(List.of("guest", "mary"), names(crew, crew.couriers));
        assertArrayEquals(new long[] {70, 60}, crew.courierBudget);
        assertEquals(0, crew.labour[crew.number("stranger")]);
    }
    @Test void aSourceVisitHoldsItsWorkerForEveryOtherDuty() {
        var crew = crew(Map.of()); int mary = crew.number("mary");
        assertEquals(20, crew.ready(mary, 20, "bread"));
        assertEquals(300, crew.ready(mary, 20, "plank"));
        assertEquals(400, crew.ready(mary, 400, ""));
    }
    @Test void absencesAreOrderedAndJoined() {
        var crew = crew(Map.of("zoe", List.of(new Absence(50, 60), new Absence(10, 30), new Absence(20, 40))));
        assertEquals(List.of(new Absence(10, 40), new Absence(50, 60)), crew.absences.get(crew.number("zoe")));
        assertEquals(List.of(), crew.absences.get(crew.number("adam")));
    }
}
