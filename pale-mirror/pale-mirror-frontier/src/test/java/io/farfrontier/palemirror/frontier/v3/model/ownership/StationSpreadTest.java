package io.farfrontier.palemirror.frontier.v3.model.ownership;

import static org.junit.jupiter.api.Assertions.*;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.*;
import org.junit.jupiter.api.Test;

class StationSpreadTest {
    private static final SubjectId A = new SubjectId("station:a"), B = new SubjectId("station:b"), C = new SubjectId("station:c");
    private static ProductionWorkplace bread(SubjectId station, long batches) {
        return new ProductionWorkplace(station, "bread", batches, Map.of("wheat", 3 * batches), Map.of("charcoal", Math.ceilDiv(batches, 5)));
    }
    private static Map<SubjectId, Long> batches(List<ProductionWorkplace> work) {
        var result = new HashMap<SubjectId, Long>(); work.forEach(value -> result.merge(value.station(), value.batches(), Math::addExact)); return result;
    }
    private static List<ProductionWorkplace> spread(List<ProductionWorkplace> selected, Set<SubjectId> occupied) {
        return StationSpread.spread(selected, Map.of("bread", Set.of(A, B, C)), occupied, recipe -> 21);
    }

    @Test void freeOvensTakeOneLoadEachAndNothingIsAddedToThePlan() {
        var result = spread(List.of(bread(A, 150)), Set.of());
        assertEquals(Map.of(A, 108L, B, 21L, C, 21L), batches(result));
        assertEquals(450, result.stream().mapToLong(work -> work.materials().get("wheat")).sum());
        assertTrue(result.stream().allMatch(work -> work.fuels().get("charcoal") > 0));
    }
    @Test void aNearlyEmptyOvenIsFilledUp() {
        assertEquals(Map.of(A, 57L, B, 21L, C, 21L), batches(spread(List.of(bread(A, 93), bread(B, 3), bread(C, 3)), Set.of())));
    }
    @Test void anOvenWithAnOrderAndAStationWithOtherWorkAreLeftAlone() {
        var other = new ProductionWorkplace(C, "arrows", 4, Map.of("stick", 4L), Map.of());
        assertEquals(Map.of(A, 150L, C, 4L), batches(spread(List.of(bread(A, 150), other), Set.of(B))));
    }
    @Test void aSmallPlanStaysInOneOven() {
        assertEquals(Map.of(A, 30L), batches(spread(List.of(bread(A, 30)), Set.of())));
    }
}
