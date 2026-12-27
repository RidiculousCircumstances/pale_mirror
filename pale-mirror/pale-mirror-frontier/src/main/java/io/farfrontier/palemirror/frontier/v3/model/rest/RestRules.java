package io.farfrontier.palemirror.frontier.v3.model.rest;

/** Hashed balance of sleep. A rested person loses one unit per awake interval and regains one per asleep interval;
 * the thresholds name how tired they are. The nightly hours are a preference, exhaustion is not. */
public record RestRules(int sleepStartTick, int sleepTicks, int personalSpreadTicks, int capacityUnits, int awakeTicksPerUnit,
        int asleepTicksPerUnit, int nightSleepBelowUnits, int tiredBelowUnits, int veryTiredBelowUnits, int floorRecoveryPermille,
        int guardServiceTicks, int nightWatchPermille, LeisureRules leisure) {
    public RestRules(int sleepStartTick, int sleepTicks, int personalSpreadTicks, int capacityUnits, int awakeTicksPerUnit, int asleepTicksPerUnit, int nightSleepBelowUnits,
            int tiredBelowUnits, int veryTiredBelowUnits, int floorRecoveryPermille, int guardServiceTicks, int nightWatchPermille) {
        this(sleepStartTick, sleepTicks, personalSpreadTicks, capacityUnits, awakeTicksPerUnit, asleepTicksPerUnit, nightSleepBelowUnits, tiredBelowUnits, veryTiredBelowUnits,
                floorRecoveryPermille, guardServiceTicks, nightWatchPermille, LeisureRules.initial());
    }
    public RestRules {
        java.util.Objects.requireNonNull(leisure);
        if (sleepStartTick < 1 || sleepTicks < 1 || personalSpreadTicks < 0 || personalSpreadTicks >= Math.min(sleepStartTick, sleepTicks)
                || capacityUnits < 1 || capacityUnits > 1_000_000 || awakeTicksPerUnit < 1 || asleepTicksPerUnit < 1
                || veryTiredBelowUnits < 1 || tiredBelowUnits <= veryTiredBelowUnits || nightSleepBelowUnits <= tiredBelowUnits
                || nightSleepBelowUnits > capacityUnits || floorRecoveryPermille < 1 || floorRecoveryPermille > 1_000
                || guardServiceTicks < 1 || nightWatchPermille < 0 || nightWatchPermille > 1_000)
            throw new IllegalArgumentException("invalid sleep balance");
    }
    /** People turn in around nine in the evening and wake around five, each an hour earlier or later by habit.
     * One missed night makes a person very tired by the next afternoon; the floor restores four fifths of what a bed does.
     * Guards serve twelve hours, half of them by night. */
    public static RestRules initial() { return new RestRules(15_000, 8_000, 1_000, 1_000, 40, 20, 750, 280, 140, 800, 12_000, 500); }
    public String canonicalText() {
        return sleepStartTick + ":" + sleepTicks + ":" + personalSpreadTicks + ":" + capacityUnits + ":" + awakeTicksPerUnit + ":" + asleepTicksPerUnit
                + ":" + nightSleepBelowUnits + ":" + tiredBelowUnits + ":" + veryTiredBelowUnits + ":" + floorRecoveryPermille
                + ":" + guardServiceTicks + ":" + nightWatchPermille + ":" + leisure.canonicalText();
    }
}
