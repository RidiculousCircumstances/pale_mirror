package io.farfrontier.palemirror.frontier.v3.model.rest;

import static org.junit.jupiter.api.Assertions.*;
import io.farfrontier.palemirror.frontier.v3.model.FrontierRuleset;
import io.farfrontier.palemirror.frontier.v3.model.SettlementDailySchedule;
import io.farfrontier.palemirror.frontier.v3.model.SettlementDailySchedule.Window;
import org.junit.jupiter.api.Test;

class ResidentFatigueTest {
    private static final RestRules RULES = RestRules.initial();
    private static final FrontierRuleset.ResidentLife LIFE = FrontierRuleset.ResidentLife.dailyBreadMeals().withRest(RULES);

    @Test void anOrdinaryNightRepaysAnOrdinaryDay() {
        var person = ResidentFatigue.rested(0, RULES);
        for (long day = 0; day < 10; day++) {
            person = person.changed(ResidentFatigue.Mode.IN_BED, day * 24_000 + 15_000, RULES);
            assertEquals(ResidentFatigue.Level.RESTED, person.level(RULES));
            person = person.changed(ResidentFatigue.Mode.AWAKE, day * 24_000 + 23_000, RULES);
            assertTrue(person.full(RULES));
        }
    }
    @Test void tirednessComesOnlyFromMissedSleep() {
        var person = ResidentFatigue.rested(0, RULES);
        assertEquals(ResidentFatigue.Level.RESTED, person.through(24_000, RULES).level(RULES));
        assertEquals(ResidentFatigue.Level.TIRED, person.through(30_000, RULES).level(RULES));
        assertEquals(ResidentFatigue.Level.VERY_TIRED, person.through(36_000, RULES).level(RULES));
        assertEquals(40_000, person.boundTick(RULES));
        assertEquals(ResidentFatigue.Level.EXHAUSTED, person.through(40_000, RULES).level(RULES));
        assertEquals(0, person.through(90_000, RULES).restUnits());
    }
    @Test void oneLongIntervalEqualsManyShortOnes() {
        for (var mode : ResidentFatigue.Mode.values()) {
            var start = new ResidentFatigue(500, 7, 0, mode); var steps = start;
            for (long tick = 7; tick <= 6_007; tick += 13) steps = steps.through(tick, RULES);
            assertEquals(start.through(steps.evaluatedTick(), RULES), steps);
        }
    }
    @Test void theFloorRestoresLessThanABedAndItsWakingTickIsExact() {
        var bed = new ResidentFatigue(600, 0, 0, ResidentFatigue.Mode.IN_BED);
        var floor = new ResidentFatigue(600, 0, 0, ResidentFatigue.Mode.ON_FLOOR);
        assertEquals(8_000, bed.boundTick(RULES)); assertEquals(10_000, floor.boundTick(RULES));
        assertFalse(floor.through(9_999, RULES).full(RULES)); assertTrue(floor.through(10_000, RULES).full(RULES));
    }
    @Test void thePlannerExpectsPartOfEveryWakingHourAndNoHourIsForbidden() {
        var day = SettlementDailySchedule.from(LIFE);
        assertEquals(Window.WORK, day.windowAt(11_999)); assertEquals(Window.WORK, day.windowAt(14_999));
        assertEquals(Window.SLEEP, day.windowAt(15_000)); assertEquals(Window.WORK, day.windowAt(23_000));
        assertEquals(12_000, day.workTicksPerDay());
        assertEquals(23_000, day.workStart(16_000)); assertEquals(500, day.workStart(500));
        for (long tick : new long[] {0, 14_000, 16_000, 23_500}) assertTrue(day.admitsWork(tick));
        assertEquals(12_000, day.workTicksBetween(0, 24_000)); assertEquals(9_000, day.workTicksBetween(0, 12_000));
        for (long work : new long[] {1, 750, 12_000, 12_001, 30_000})
            assertTrue(day.workTicksBetween(4_000, day.workCompletionTick(4_000, work) - 4_000) >= work);
        var old = SettlementDailySchedule.from(FrontierRuleset.ResidentLife.dailyBreadMeals());
        assertEquals(2, old.segments().size()); assertEquals(24_000, old.workStart(16_000));
        assertTrue(old.admitsWork(11_999)); assertFalse(old.admitsWork(12_000));
        assertThrows(IllegalArgumentException.class, () -> FrontierRuleset.ResidentLife.dailyBreadMeals()
                .withRest(new RestRules(11_000, 8_000, 1_000, 1_000, 40, 20, 750, 280, 140, 800, 12_000, 500)));
    }
}
