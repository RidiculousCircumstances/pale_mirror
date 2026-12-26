package io.farfrontier.palemirror.frontier.v3.model.work;

/** Balance of the common choice: how close a date makes work urgent, and how long reserve work may wait. */
public record WorkRules(long urgentTicks, long patienceTicks) {
    public WorkRules {
        if (urgentTicks < 0 || patienceTicks < 1) throw new IllegalArgumentException("invalid work choice rules");
    }
}
