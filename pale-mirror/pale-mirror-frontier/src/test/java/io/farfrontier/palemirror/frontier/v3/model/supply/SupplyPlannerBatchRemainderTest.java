package io.farfrontier.palemirror.frontier.v3.model.supply;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SupplyPlannerBatchRemainderTest {
    private static final SupplyPolicy POLICY = new SupplyPolicy(1000, 1, 64, 100, 100, false);
    private static SupplyPlanner.Stock stock(long quantity, long target) {
        return new SupplyPlanner.Stock(quantity, 0, 0, target, 0, 0, 1, POLICY);
    }
    @Test void smallToolNeedsKeepWholeUpstreamBatchesAndShareTheirSurplusWithoutInventingStock() {
        var processes = List.of(
                new SupplyPlanner.Process("hoe", "hoe", 1, Map.of("stick", 2, "iron", 2), 0, Map.of(), 0, 10, 10, 10),
                new SupplyPlanner.Process("pick", "pick", 1, Map.of("stick", 2, "iron", 3), 0, Map.of(), 0, 10, 10, 10),
                new SupplyPlanner.Process("sticks", "stick", 4, Map.of("plank", 2), 0, Map.of(), 0, 10, 10, 10),
                new SupplyPlanner.Process("planks", "plank", 4, Map.of("log", 1), 0, Map.of(), 0, 10, 10, 10));
        var stocks = new HashMap<>(Map.of("hoe", stock(0, 1), "pick", stock(0, 1), "stick", stock(0, 0),
                "plank", stock(0, 0), "log", stock(0, 0), "iron", stock(5, 0)));
        var blocked = new SupplyPlanner().plan(stocks, processes);
        assertEquals(4, blocked.require("stick").recoveryProduction(), "two consumers share one four-stick batch");
        assertEquals(4, blocked.require("plank").recoveryProduction(), "two planks require a real whole batch");
        assertEquals(4, blocked.require("stick").purchase(), "a speculative recovery batch does not hide the actual fallback shortage");
        assertEquals(1, blocked.require("log").purchase(), "the actual missing root remains visible");
        assertEquals(0, blocked.require("hoe").production()); assertEquals(0, blocked.require("plank").production());
        stocks.put("log", stock(1, 0));
        var resumed = new SupplyPlanner().plan(stocks, processes);
        assertEquals(4, resumed.require("plank").production()); assertEquals(0, resumed.require("plank").purchase());
        assertEquals(1, resumed.backedRecipes().get("planks")); assertEquals(0, resumed.require("log").purchase());
        assertEquals(0, resumed.require("stick").production(), "unmade planks are coverage, never executable present inputs");
        assertEquals(4, resumed.require("stick").recoveryProduction());
    }
}
