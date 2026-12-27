package io.farfrontier.palemirror.frontier.v3.model.rest;

/** Hashed balance of free time. Every waking hour uses up a little of a person's leisure and an hour off gives back much more. */
public record LeisureRules(int capacityUnits, int awakeTicksPerUnit, int leisureTicksPerUnit, int neededBelowUnits, int welcomeBelowUnits,
        int idleTicks, int eveningTicks, int companyLimit) {
    public LeisureRules {
        if (capacityUnits < 1 || capacityUnits > 1_000_000 || awakeTicksPerUnit < 1 || leisureTicksPerUnit < 1 || neededBelowUnits < 1
                || welcomeBelowUnits < neededBelowUnits || welcomeBelowUnits > capacityUnits || idleTicks < 1 || eveningTicks < 0 || companyLimit < 1 || companyLimit > 16)
            throw new IllegalArgumentException("invalid leisure balance");
    }
    /** An hour before bed people stop for company and a bench: the walk home is due anyway, and bed waits until they had enough. Somebody without work sits down sooner.
     * Only a person who missed all that leaves work for it. */
    public static LeisureRules initial() { return new LeisureRules(1_000, 30, 2, 250, 700, 400, 1_000, 5); }
    public String canonicalText() {
        return capacityUnits + ":" + awakeTicksPerUnit + ":" + leisureTicksPerUnit + ":" + neededBelowUnits + ":" + welcomeBelowUnits + ":" + idleTicks + ":" + eveningTicks + ":" + companyLimit;
    }
}
