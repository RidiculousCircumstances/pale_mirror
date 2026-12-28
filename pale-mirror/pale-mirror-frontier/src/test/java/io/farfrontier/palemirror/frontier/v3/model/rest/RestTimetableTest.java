package io.farfrontier.palemirror.frontier.v3.model.rest;

import static org.junit.jupiter.api.Assertions.*;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import org.junit.jupiter.api.Test;

class RestTimetableTest {
    private static final RestRules RULES = RestRules.initial();
    private static final RestTimetable DAY = new RestTimetable(24_000, 15_000, 8_000, 0, 0);
    private static ResidentFatigue awake(int units, long tick) { return new ResidentFatigue(units, tick, 0, ResidentFatigue.Mode.AWAKE); }

    @Test void nightAsksForSleepEarlierThanDayAndDutyOnlyAtExhaustion() {
        assertTrue(DAY.sleepy(awake(740, 15_000), RULES, 15_000)); assertFalse(DAY.sleepy(awake(740, 14_000), RULES, 14_000));
        assertTrue(DAY.sleepy(awake(139, 5_000), RULES, 5_000)); assertFalse(DAY.sleepy(awake(140, 5_000), RULES, 5_000));
        assertFalse(DAY.sleepy(awake(900, 16_000), RULES, 16_000));
        var guard = new RestTimetable(24_000, 2_000, 8_000, 10_000, 16_000);
        assertFalse(guard.sleepy(awake(1, 15_000), RULES, 15_000)); assertTrue(guard.sleepy(awake(0, 15_000), RULES, 15_000));
    }
    @Test void aSleeperRisesRestedWhateverTheHourAndDutyCallsOnlyTheFit() {
        var sleeper = new ResidentFatigue(700, 15_000, 0, ResidentFatigue.Mode.IN_BED);
        assertFalse(DAY.wakes(sleeper, RULES, 20_999)); assertTrue(DAY.wakes(sleeper, RULES, 21_000));
        assertEquals(21_000, DAY.nextChange(sleeper, RULES, 15_000));
        var guard = new RestTimetable(24_000, 2_000, 8_000, 10_000, 16_000);
        assertTrue(guard.wakes(new ResidentFatigue(500, 12_000, 0, ResidentFatigue.Mode.IN_BED), RULES, 12_000));
        assertFalse(guard.wakes(new ResidentFatigue(200, 12_000, 0, ResidentFatigue.Mode.IN_BED), RULES, 12_000));
    }
    @Test void theAnnouncedInstantIsExactlyWhenTheAnswerChanges() {
        for (int units : new int[] {1_000, 760, 300, 141}) for (long tick : new long[] {0, 9_000, 14_999, 16_000, 23_000}) {
            var person = awake(units, tick); boolean now = DAY.sleepy(person, RULES, tick); long next = DAY.nextChange(person, RULES, tick);
            for (long at = tick; at < next; at += 7) assertEquals(now, DAY.sleepy(person, RULES, at));
            assertEquals(now, DAY.sleepy(person, RULES, next - 1));
        }
    }
    @Test void habitsDifferButNeverChange() {
        var starts = new java.util.HashSet<Integer>();
        for (int index = 0; index < 30; index++) {
            var id = new SubjectId("resident:1-" + index); var own = RestTimetable.of(id, 24_000, RULES);
            assertEquals(own, RestTimetable.of(id, 24_000, RULES)); assertTrue(Math.abs(own.sleepStart() - 15_000) <= 1_000); starts.add(own.sleepStart());
        }
        assertTrue(starts.size() > 5);
    }
    @Test void aFewPeopleLiveByNightAndSleepByDay() {
        var rules = RULES.withNightPeople(5);
        for (int home = 1; home <= 3; home++) {
            int night = 0;
            for (int index = 1; index <= 30; index++) {
                var id = new SubjectId("resident:" + home + "-" + index); var hours = RestTimetable.of(id, 24_000, rules);
                if (hours.equals(RestTimetable.of(id, 24_000, RULES))) assertTrue(Math.abs(hours.sleepStart() - 15_000) <= 1_000);
                else { night++; assertTrue(Math.abs(hours.sleepStart() - 3_000) <= 1_000); assertEquals(RestTimetable.Hours.ANYTHING, hours.at(18_000)); }
            }
            assertTrue(night >= 4 && night <= 8, "night people " + night);
        }
        assertEquals(RestTimetable.of(new SubjectId("resident:1-5"), java.util.Optional.of(io.farfrontier.palemirror.frontier.v3.model.security.GuardShift.DAY), 24_000, RULES),
                RestTimetable.of(new SubjectId("resident:1-5"), java.util.Optional.of(io.farfrontier.palemirror.frontier.v3.model.security.GuardShift.DAY), 24_000, rules));
        assertNotEquals(RULES.canonicalText(), rules.canonicalText()); assertEquals(RULES.canonicalText(), RULES.withNightPeople(0).canonicalText());
    }
}
