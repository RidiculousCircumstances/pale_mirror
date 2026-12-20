package io.farfrontier.palemirror.frontier.v3.model.supply;

import static io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;

class EquipmentRecoverySearchTest {
    private BatchProductionPlanning.Query bread(long deadline) {
        var wear = new FiniteProductionCapacity(Map.of("hoe#existing", 10L), java.util.stream.IntStream.rangeClosed(1, 10)
                .mapToObj(n -> new FiniteProductionCapacity.Limit(n, n)).toList());
        var ps = List.of(new SupplyPlanner.Process("field", "grain", 1, Map.of(), 0, Map.of(), 0, 10, 10, 10, 10,
                        Map.of("farmer", 1000L), 1, List.of(), Optional.of(wear)),
                new SupplyPlanner.Process("bakery", "bread", 1, Map.of("grain", 3), 0, Map.of(), 0, 5, 5, 6),
                new SupplyPlanner.Process("forge", "hoe", 1, Map.of("iron", 1), 1, Map.of("coal", 50L), 0, 20, 20, 1));
        var stock = Map.of("iron", 1L, "coal", 1L, "grain", 0L, "hoe", 0L, "bread", 0L);
        var prices = Map.of("iron", 1L, "coal", 1L, "grain", 1L, "hoe", 100L, "bread", 100L);
        var basis = new Basis(ps, stock, Map.of(), Map.of("farmer", 1000L), Map.of(), prices, Map.of());
        return new BatchProductionPlanning.Query(basis, List.of(), List.of(new Goal("bread", 6, deadline,
                Set.of("bakery"), false)), List.of(0), Map.of(), Map.of(), false);
    }

    @Test void unfinishedThirdProbeIsRecheckedWithoutReplayingEverySmallerQuantity() {
        var first = new BatchProductionPlanning.Search(bread(1000), 60);
        assertFalse(first.advance());
        assertEquals("PAUSED", first.review().stop());
        while (!first.advance()) {}
        assertEquals("STEPS", first.review().stop());
        assertEquals(2, first.review().nextProbe());
        assertEquals(2L, first.result().quantities().get("bread"));
        var next = new BatchProductionPlanning.Search(bread(1000), 60);
        next.resume(first.tail());
        while (!next.advance()) {}
        assertTrue(next.review().resumed());
        assertEquals(120, first.review().work() + next.review().work());
        assertEquals(3L, next.result().quantities().get("bread"));
        var changed = new BatchProductionPlanning.Search(bread(1), 60);
        changed.resume(first.tail());
        while (!changed.advance()) {}
        assertFalse(changed.review().resumed());
        assertEquals(0L, changed.result().quantities().get("bread"));
    }

    @Test void completedSampleHasNoContinuationEvenWithUnexaminedQuantities() {
        var stock = Map.of("x", 100L);
        var q = new BatchProductionPlanning.Query(new Basis(List.of(), stock, Map.of(), Map.of(), Map.of(), stock, Map.of()),
                List.of(), List.of(new Goal("x", 100, 1, Set.of(), false)), List.of(0), Map.of(), Map.of(), false);
        var search = new BatchProductionPlanning.Search(q, 12000);
        while (!search.advance()) {}
        assertEquals("QUANTITY_SAMPLE", search.review().stop());
        assertTrue(search.review().work() < 12000);
        assertNull(search.tail());
    }
}
