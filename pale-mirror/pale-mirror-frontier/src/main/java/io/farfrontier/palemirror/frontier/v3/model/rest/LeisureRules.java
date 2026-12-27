package io.farfrontier.palemirror.frontier.v3.model.rest;

/** Hashed balance of free time. Every waking hour uses up a little of a person's leisure and an hour off gives back much more. */
public record LeisureRules(int capacityUnits, int awakeTicksPerUnit, int leisureTicksPerUnit, int neededBelowUnits, int welcomeBelowUnits,
        int idleTicks, int companyLimit) {
    public LeisureRules {
        if (capacityUnits < 1 || capacityUnits > 1_000_000 || awakeTicksPerUnit < 1 || leisureTicksPerUnit < 1 || neededBelowUnits < 1
                || welcomeBelowUnits < neededBelowUnits || welcomeBelowUnits > capacityUnits || idleTicks < 1 || companyLimit < 1 || companyLimit > 16)
            throw new IllegalArgumentException("invalid leisure balance");
    }
    /** About two and a half hours off in a waking day, taken in one or two parts. Somebody without work takes them sooner, but not for a few minutes on a bench. */
    public static LeisureRules initial() { return new LeisureRules(1_000, 20, 3, 500, 650, 400, 5); }
    public String canonicalText() {
        return capacityUnits + ":" + awakeTicksPerUnit + ":" + leisureTicksPerUnit + ":" + neededBelowUnits + ":" + welcomeBelowUnits + ":" + idleTicks + ":" + companyLimit;
    }
}
