package io.farfrontier.palemirror.frontier.v3.model.supply;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;

class StationLoadTest {
    private static ProductionChainAllocation.Release part(String process, long batches, long start, long end) {
        return new ProductionChainAllocation.Release(process, batches, start, end, Map.of("wheat", batches * 3), Map.of("coal", Math.ceilDiv(batches, 5)));
    }

    @Test void oneLitOvenTakesTheFollowingLoavesUpToItsCapacity() {
        var parts = List.of(part("bread", 30, 900, 2_000), part("bread", 1, 100, 200), part("bread", 6, 400, 800));
        assertEquals(1, StationLoad.first(parts).orElseThrow().batches());
        var load = StationLoad.full(parts, part -> part.process().equals("bread"), 21).orElseThrow();
        assertEquals(21, load.batches());
        assertEquals(Map.of("wheat", 63L), load.inputs());
        assertEquals(100, load.startsAt());
        assertEquals(1, 1 + StationLoad.full(List.of(), part -> true, 21).stream().count());
    }

    @Test void otherWorkPlannedInBetweenIsNotKeptWaiting() {
        var parts = List.of(part("bread", 2, 100, 200), part("bread", 3, 250, 400), part("tool", 1, 500, 600), part("bread", 9, 700, 900));
        assertEquals(5, StationLoad.full(parts, part -> part.process().equals("bread"), 21).orElseThrow().batches());
    }

    @Test void aPartLargerThanTheStationIsLeftAsPlanned() {
        assertEquals(30, StationLoad.full(List.of(part("bread", 30, 0, 10)), part -> true, 21).orElseThrow().batches());
    }
}
