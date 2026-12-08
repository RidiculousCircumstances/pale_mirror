package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GoodsTransportValuationTest {
    @Test void opportunityChargesOnlyLostWorkWhileProvisionsCoverTheWholeJourney() {
        var life = FrontierRulesets.marketQuarryGraybox().residentLife();
        var food = life.foods().require(FoodCatalog.BREAD);
        long free = life.workTicks() + 1L;
        var night = GoodsTransportValuation.estimate(life, food, FixedScalar.ONE, free, 2_000, 2);
        var crossing = GoodsTransportValuation.estimate(life, food, FixedScalar.ONE, life.workTicks() - 500L, 2_000, 2);
        assertEquals(0, night.workerTicks());
        assertEquals(1_000, crossing.workerTicks());
        assertEquals(night.resourceExpense(), crossing.resourceExpense());
        long journey = 2L * life.dayTicks() + 2_000;
        var onward = GoodsTransportValuation.estimate(life, food, FixedScalar.ONE, free, journey, 2);
        var earlier = GoodsTransportValuation.estimate(life, food, FixedScalar.ONE, life.workTicks() - 500L, journey, 2);
        assertEquals(4L * life.workTicks(), onward.workerTicks());
        assertEquals(onward.workerTicks() + 1_000, earlier.workerTicks());
        assertTrue(onward.resourceExpense().raw() > 0);
        assertEquals(onward.resourceExpense(), earlier.resourceExpense(), "FREE travel still consumes provisions");
    }
}
