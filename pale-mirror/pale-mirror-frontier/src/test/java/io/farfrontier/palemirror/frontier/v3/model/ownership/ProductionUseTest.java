package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.FrontierRulesets;
import io.farfrontier.palemirror.frontier.v3.persistence.ResourceStockCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ProductionUseTest {
    private static final String LOG = "minecraft:oak_log", IRON = "minecraft:raw_iron";

    private static ProductionUse steady(int days, Map<String, Long> daily) {
        var use = ProductionUse.NONE;
        for (int day = 1; day <= days; day++) use = use.used(daily).on(day);
        return use;
    }
    @Test void aSteadyUseIsLearnedWithinDaysAndForgottenWhenItStops() {
        var use = steady(24, Map.of(LOG, 40L));
        assertTrue(Math.abs(use.dailyMilli().get(LOG) - 40_000) < 100, use.toString());
        assertTrue(steady(4, Map.of(LOG, 40L)).dailyMilli().get(LOG) > 25_000);
        assertTrue(steady(1, Map.of(LOG, 40L)).dailyMilli().get(LOG) <= 10_000, "one busy day is not yet a habit");
        assertFalse(use.on(64).dailyMilli().containsKey(LOG));
        assertSame(use, use.on(24), "nothing closes inside a day");
        assertEquals(use.used(Map.of(LOG, 5L)).current(), Map.of(LOG, 5L));
    }
    @Test void daysWithoutAnAcceptedPlanShareTheirUse() {
        assertEquals(ProductionUse.NONE.used(Map.of(LOG, 20L)).on(1).used(Map.of(LOG, 20L)).on(2).dailyMilli(),
                ProductionUse.NONE.used(Map.of(LOG, 40L)).on(2).dailyMilli());
    }
    @Test void everyInputGetsTwoAndAHalfDaysOfItsOwnUseOnlyUnderTheNewestRules() {
        var use = steady(40, Map.of(LOG, 40L, IRON, 2L, "test:unknown", 9L));
        var reserves = use.reserves(FrontierRulesets.installed("frontier-v3-natural-solo-30-r18"));
        assertEquals(Set.of(LOG, IRON), reserves.keySet(), "goods without a declared supply policy cannot be ordered");
        assertTrue(Math.abs(reserves.get(LOG) - 100) <= 1 && Math.abs(reserves.get(IRON) - 5) <= 1, reserves.toString());
        assertEquals(Map.of(), use.reserves(FrontierRulesets.installed("frontier-v3-natural-solo-30-r17")));
    }
    @Test void theGrainReserveGrowsWithTheBakingInsteadOfStartingFull() {
        var rules = FrontierRulesets.installed("frontier-v3-natural-solo-30-r18"); var grain = "minecraft:wheat";
        assertEquals(Map.of(), ProductionUse.NONE.reserves(rules), "nothing is baked yet, so ripe grain goes to the ovens first");
        long early = steady(2, Map.of(grain, 200L)).reserves(rules).get(grain), settled = steady(24, Map.of(grain, 200L)).reserves(rules).get(grain);
        assertTrue(early < settled / 2 && Math.abs(settled - 500) <= 5, early + " then " + settled);
    }
    @Test void aStoreSavedBeforeUseWasRecordedStillLoads() {
        var stock = ResourceConsumptionStockTest.plan(ResourceConsumptionStockTest.stock(6), 1, List.of(ResourceConsumptionStockTest.commitment()));
        var bytes = ResourceStockCodec.snapshot(stock);
        var old = Arrays.copyOf(bytes, bytes.length - 16); old[0] = 36;
        assertEquals(stock, ResourceStockCodec.snapshot(old));
        assertThrows(IllegalArgumentException.class, () -> ResourceStockCodec.snapshot(Arrays.copyOf(bytes, bytes.length - 16)));
    }
}
