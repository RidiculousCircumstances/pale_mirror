package io.farfrontier.palemirror.frontier.v3.model.supply;

import io.farfrontier.palemirror.frontier.v3.model.FrontierRulesets;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class PlanSpacingTest {
    @Test void ordinaryChangesGatherUntilTheIntervalAfterTheLastReview() {
        var rules = SupplyPlanningRules.disabled().spacingPlans(300);
        assertEquals(1_300, rules.nextPlanAt(1_000, 1_001));
        assertEquals(1_300, rules.nextPlanAt(1_000, 1_300));
        assertEquals(2_000, rules.nextPlanAt(1_000, 2_000));
    }

    @Test void olderRulesReviewEveryChangeAtOnceAndKeepTheirText() {
        var old = FrontierRulesets.installed("frontier-v3-natural-solo-30-r17").goodsTrade().supplyPlanning();
        assertEquals(1_001, old.nextPlanAt(1_000, 1_001));
        assertFalse(old.canonicalText().contains("planSpacing"));
        var next = FrontierRulesets.installed("frontier-v3-natural-solo-30-r18").goodsTrade().supplyPlanning();
        assertTrue(next.planSpacingTicks() > 0);
        assertTrue(next.canonicalText().contains("planSpacing"));
    }
}
