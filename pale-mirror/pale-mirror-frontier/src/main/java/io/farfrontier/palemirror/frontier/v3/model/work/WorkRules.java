package io.farfrontier.palemirror.frontier.v3.model.work;

/** Balance of the common choice: how close a date makes work urgent, how long reserve work may wait,
 * how many field cells one farmer reserves at a time, and how much a necessary trip to a station brings along. */
public record WorkRules(long urgentTicks, long patienceTicks, int fieldShare, int tripLoad, int tripDeliveries) {
    public WorkRules {
        if (urgentTicks < 0 || patienceTicks < 1 || fieldShare < 1 || tripLoad < 1 || tripLoad > 64 || tripDeliveries < 1 || tripDeliveries > 4) throw new IllegalArgumentException("invalid work choice rules");
    }
    public String canonicalText() { return "commonWork=" + urgentTicks + ":" + patienceTicks + ":" + fieldShare + ":" + tripLoad + ":" + tripDeliveries; }
}
