package io.farfrontier.palemirror.frontier.v3.model.rest;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.security.GuardShift;
import java.util.Objects;
import java.util.Optional;

/** What one person's hours prefer, and what they then do about being tired. Hours shift priorities; they forbid nothing:
 * by day only great tiredness sends a person to bed, at night ordinary tiredness is enough, on duty only exhaustion.
 * This is the single decision behind going to sleep, waking and being offered new work. */
public record RestTimetable(int dayTicks, int sleepStart, int sleepTicks, int dutyStart, int dutyTicks) {
    public enum Hours { ANYTHING, SLEEP, DUTY }

    public RestTimetable {
        if (dayTicks < 2 || sleepStart < 0 || sleepStart >= dayTicks || sleepTicks < 1 || sleepTicks >= dayTicks
                || dutyStart < 0 || dutyStart >= dayTicks || dutyTicks < 0 || dutyTicks + sleepTicks > dayTicks)
            throw new IllegalArgumentException("invalid personal timetable");
    }
    /** A habit of the person, not a shift: some turn in earlier, some later, and a few live by night. */
    public static RestTimetable of(SubjectId person, int dayTicks, RestRules rules) {
        int trait = Objects.requireNonNull(person).value().hashCode(), habit = Math.floorMod(trait, 2 * rules.personalSpreadTicks() + 1) - rules.personalSpreadTicks();
        if (rules.nightPersonOneIn() > 0 && Math.floorMod(trait, rules.nightPersonOneIn()) == 0) habit += dayTicks / 2;
        return new RestTimetable(dayTicks, Math.floorMod(rules.sleepStartTick() + habit, dayTicks), rules.sleepTicks(), 0, 0);
    }
    /** A guard serves by day or by night. Most of the free time follows the watch, so the guard is up well before the next one. */
    public static RestTimetable of(SubjectId person, Optional<GuardShift> shift, int dayTicks, RestRules rules) {
        if (shift.isEmpty()) return of(person, dayTicks, rules);
        int start = shift.orElseThrow() == GuardShift.DAY ? 0 : dayTicks / 2, free = Math.max(0, dayTicks - rules.guardServiceTicks() - rules.sleepTicks());
        return new RestTimetable(dayTicks, Math.floorMod(start + rules.guardServiceTicks() + free * 3 / 4, dayTicks), rules.sleepTicks(), start, rules.guardServiceTicks());
    }
    /** Ticks since the last watch ended, zero during one. */
    public long sinceDuty(long tick) { return at(tick) == Hours.DUTY || dutyTicks == 0 ? 0 : Math.floorMod(tick - dutyStart - dutyTicks, (long) dayTicks); }
    public Hours at(long tick) {
        return Math.floorMod(tick - sleepStart, (long) dayTicks) < sleepTicks ? Hours.SLEEP
                : Math.floorMod(tick - dutyStart, (long) dayTicks) < dutyTicks ? Hours.DUTY : Hours.ANYTHING;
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
    /** The hours before bed. */
    private boolean evening(long tick, RestRules rules) { return Math.floorMod(tick - sleepStart + rules.leisure().eveningTicks(), (long) dayTicks) < rules.leisure().eveningTicks(); }
    /** True when this awake person should take time off: at any hour once it is really needed, sooner in the evening or while there is nothing to do. Never on duty. */
    public boolean wantsLeisure(ResidentRecreation recreation, boolean idle, RestRules rules, long tick) {
        return recreation.mode() == ResidentRecreation.Mode.BUSY && at(tick) != Hours.DUTY
                && recreation.through(tick, rules.leisure()).units() < (idle || evening(tick, rules) ? rules.leisure().welcomeBelowUnits() : rules.leisure().neededBelowUnits());
    }
    /** Time off ends when the person has had enough of it, a watch begins or they can hardly keep their eyes open. An ordinary bedtime waits. */
    public boolean leisureOver(ResidentRecreation recreation, ResidentFatigue fatigue, RestRules rules, long tick) {
        return recreation.through(tick, rules.leisure()).full(rules.leisure()) || at(tick) == Hours.DUTY || fatigue.through(tick, rules).restUnits() < rules.veryTiredBelowUnits();
    }
    /** The next instant the leisure answers can change if nobody interferes. */
    public long nextChange(ResidentRecreation recreation, RestRules rules, long tick) {
        var leisure = rules.leisure(); long next = dutyTicks == 0 ? Long.MAX_VALUE : Math.min(boundary(tick, dutyStart), boundary(tick, dutyStart + dutyTicks));
        if (leisure.eveningTicks() > 0) next = Math.min(next, Math.min(boundary(tick, sleepStart - leisure.eveningTicks()), boundary(tick, sleepStart)));
        if (recreation.mode() == ResidentRecreation.Mode.AT_LEISURE) next = Math.min(next, recreation.fullTick(leisure));
        else if (recreation.mode() == ResidentRecreation.Mode.BUSY) for (int amount : new int[] {leisure.welcomeBelowUnits(), leisure.neededBelowUnits()})
            if (recreation.through(tick, leisure).units() >= amount) next = Math.min(next, recreation.tickBelow(amount, leisure));
        return Math.max(Math.addExact(tick, 1), next);
    }
    /** The next instant either answer can change if nobody interferes. */
    public long nextChange(ResidentFatigue fatigue, RestRules rules, long tick) {
        long next = Math.min(boundary(tick, sleepStart), boundary(tick, sleepStart + sleepTicks));
        if (dutyTicks > 0) next = Math.min(next, Math.min(boundary(tick, dutyStart), boundary(tick, dutyStart + dutyTicks)));
        if (fatigue.mode().asleep()) next = Math.min(next, fatigue.boundTick(rules));
        else {
            int threshold = threshold(at(tick), rules);
            if (fatigue.through(tick, rules).restUnits() >= threshold) next = Math.min(next, fatigue.tickBelow(threshold, rules));
        }
        return Math.max(Math.addExact(tick, 1), next);
    }
    private long boundary(long tick, int hour) { return Math.addExact(tick, dayTicks - Math.floorMod(tick - hour, (long) dayTicks)); }
    private static int threshold(Hours hours, RestRules rules) {
        return switch (hours) { case SLEEP -> rules.nightSleepBelowUnits(); case ANYTHING -> rules.veryTiredBelowUnits(); case DUTY -> 1; };
    }
}
