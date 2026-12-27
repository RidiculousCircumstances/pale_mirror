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
    @Test void sleepLiesInTheFreeHoursAndTheNextShiftIsFoundAcrossIt() {
        var day = SettlementDailySchedule.from(LIFE);
        assertEquals(Window.WORK, day.windowAt(11_999)); assertEquals(Window.FREE, day.windowAt(12_000));
        assertEquals(Window.SLEEP, day.windowAt(15_000)); assertEquals(Window.FREE, day.windowAt(23_000));
        assertEquals(12_000, day.workTicksPerDay());
        for (long tick : new long[] {12_000, 16_000, 23_500}) assertEquals(24_000, day.workStart(tick));
        assertEquals(500, day.workStart(500));
        var old = SettlementDailySchedule.from(FrontierRuleset.ResidentLife.dailyBreadMeals());
        assertEquals(2, old.segments().size()); assertEquals(24_000, old.workStart(16_000));
        assertThrows(IllegalArgumentException.class, () -> FrontierRuleset.ResidentLife.dailyBreadMeals()
                .withRest(new RestRules(11_000, 8_000, 1_000, 40, 20, 280, 140, 800)));
    }
}
