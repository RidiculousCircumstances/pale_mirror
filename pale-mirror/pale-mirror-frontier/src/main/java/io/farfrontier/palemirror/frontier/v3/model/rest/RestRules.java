package io.farfrontier.palemirror.frontier.v3.model.rest;

/** Hashed balance of sleep. A rested person loses one unit per awake interval and regains one per asleep interval;
 * the thresholds name how tired they are. The nightly hours are a preference, exhaustion is not. */
public record RestRules(int sleepStartTick, int sleepTicks, int personalSpreadTicks, int capacityUnits, int awakeTicksPerUnit,
        int asleepTicksPerUnit, int nightSleepBelowUnits, int tiredBelowUnits, int veryTiredBelowUnits, int floorRecoveryPermille,
        int guardServiceTicks, int nightWatchPermille, int tiredWorkPermille, int veryTiredWorkPermille, LeisureRules leisure, int nightPersonOneIn) {
    public RestRules(int sleepStartTick, int sleepTicks, int personalSpreadTicks, int capacityUnits, int awakeTicksPerUnit, int asleepTicksPerUnit, int nightSleepBelowUnits,
            int tiredBelowUnits, int veryTiredBelowUnits, int floorRecoveryPermille, int guardServiceTicks, int nightWatchPermille) {
        this(sleepStartTick, sleepTicks, personalSpreadTicks, capacityUnits, awakeTicksPerUnit, asleepTicksPerUnit, nightSleepBelowUnits, tiredBelowUnits, veryTiredBelowUnits,
                floorRecoveryPermille, guardServiceTicks, nightWatchPermille, 880, 700, LeisureRules.initial(), 0);
    }
    public RestRules {
        java.util.Objects.requireNonNull(leisure);
        if (sleepStartTick < 1 || sleepTicks < 1 || personalSpreadTicks < 0 || personalSpreadTicks >= Math.min(sleepStartTick, sleepTicks)
                || capacityUnits < 1 || capacityUnits > 1_000_000 || awakeTicksPerUnit < 1 || asleepTicksPerUnit < 1
                || veryTiredBelowUnits < 1 || tiredBelowUnits <= veryTiredBelowUnits || nightSleepBelowUnits <= tiredBelowUnits
                || nightSleepBelowUnits > capacityUnits || floorRecoveryPermille < 1 || floorRecoveryPermille > 1_000
                || nightPersonOneIn < 0 || nightPersonOneIn == 1
                || guardServiceTicks < 1 || nightWatchPermille < 0 || nightWatchPermille > 1_000
                || veryTiredWorkPermille < 1 || tiredWorkPermille < veryTiredWorkPermille || tiredWorkPermille > 1_000)
            throw new IllegalArgumentException("invalid sleep balance");
    }
    /** People turn in around nine in the evening and wake around five, each an hour earlier or later by habit.
     * One missed night makes a person very tired by the next afternoon; the floor restores four fifths of what a bed does.
     * Guards serve twelve hours, half of them by night. A tired person works about an eighth slower, a very tired one a third. */
    public static RestRules initial() { return new RestRules(15_000, 8_000, 1_000, 1_000, 40, 20, 750, 280, 140, 800, 12_000, 500); }
    /** One person in so many is awake by night and sleeps by day. Whatever waits then, an oven already loaded or a load for it,
     * finds hands without a shift for any one trade. */
    public RestRules withNightPeople(int oneIn) {
        return new RestRules(sleepStartTick, sleepTicks, personalSpreadTicks, capacityUnits, awakeTicksPerUnit, asleepTicksPerUnit, nightSleepBelowUnits,
                tiredBelowUnits, veryTiredBelowUnits, floorRecoveryPermille, guardServiceTicks, nightWatchPermille, tiredWorkPermille, veryTiredWorkPermille, leisure, oneIn);
    }
    public String canonicalText() {
        return sleepStartTick + ":" + sleepTicks + ":" + personalSpreadTicks + ":" + capacityUnits + ":" + awakeTicksPerUnit + ":" + asleepTicksPerUnit
                + ":" + nightSleepBelowUnits + ":" + tiredBelowUnits + ":" + veryTiredBelowUnits + ":" + floorRecoveryPermille
                + ":" + guardServiceTicks + ":" + nightWatchPermille + ":" + tiredWorkPermille + ":" + veryTiredWorkPermille + ":" + leisure.canonicalText()
                + (nightPersonOneIn == 0 ? "" : ":nightPeople=" + nightPersonOneIn);
    }
}
