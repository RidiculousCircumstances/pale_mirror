package io.farfrontier.palemirror.frontier.v3.model.rest;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.Objects;

/** What one person's hours prefer, and what they then do about being tired. Hours shift priorities; they forbid nothing:
 * by day only great tiredness sends a person to bed, at night ordinary tiredness is enough, on duty only exhaustion.
 * This is the single decision behind going to sleep, waking and being offered new work. */
public record RestTimetable(int dayTicks, int sleepStart, int sleepTicks, boolean duty) {
    public enum Hours { ANYTHING, SLEEP, DUTY }

    public RestTimetable {
        if (dayTicks < 2 || sleepStart < 0 || sleepStart >= dayTicks || sleepTicks < 1 || sleepTicks >= dayTicks)
            throw new IllegalArgumentException("invalid personal timetable");
    }
    /** A habit of the person, not a shift: some turn in earlier, some later. */
    public static RestTimetable of(SubjectId person, int dayTicks, RestRules rules) {
        int habit = Math.floorMod(Objects.requireNonNull(person).value().hashCode(), 2 * rules.personalSpreadTicks() + 1) - rules.personalSpreadTicks();
        return new RestTimetable(dayTicks, Math.floorMod(rules.sleepStartTick() + habit, dayTicks), rules.sleepTicks(), false);
    }
    public Hours at(long tick) {
        return Math.floorMod(tick - sleepStart, (long) dayTicks) < sleepTicks ? Hours.SLEEP : duty ? Hours.DUTY : Hours.ANYTHING;
    }
    /** True when this awake person should lie down now instead of starting anything new. */
    public boolean sleepy(ResidentFatigue fatigue, RestRules rules, long tick) {
        return !fatigue.mode().asleep() && fatigue.through(tick, rules).restUnits() < threshold(at(tick), rules);
    }
    /** A sleeper gets up when fully rested. Duty calls earlier, but not a person who could hardly stand. */
    public boolean wakes(ResidentFatigue fatigue, RestRules rules, long tick) {
        var now = fatigue.through(tick, rules);
        return now.full(rules) || at(tick) == Hours.DUTY && now.level(rules) == ResidentFatigue.Level.RESTED;
    }
    /** The next instant either answer can change if nobody interferes. */
    public long nextChange(ResidentFatigue fatigue, RestRules rules, long tick) {
        long next = Math.addExact(tick, dayTicks - Math.floorMod(tick - sleepStart, (long) dayTicks));
        long end = Math.addExact(tick, dayTicks - Math.floorMod(tick - sleepStart - sleepTicks, (long) dayTicks));
        next = Math.min(next, end);
        if (fatigue.mode().asleep()) next = Math.min(next, fatigue.boundTick(rules));
        else {
            int threshold = threshold(at(tick), rules);
            if (fatigue.through(tick, rules).restUnits() >= threshold) next = Math.min(next, fatigue.tickBelow(threshold, rules));
        }
        return Math.max(Math.addExact(tick, 1), next);
    }
    private static int threshold(Hours hours, RestRules rules) {
        return switch (hours) { case SLEEP -> rules.nightSleepBelowUnits(); case ANYTHING -> rules.veryTiredBelowUnits(); case DUTY -> 1; };
    }
}
