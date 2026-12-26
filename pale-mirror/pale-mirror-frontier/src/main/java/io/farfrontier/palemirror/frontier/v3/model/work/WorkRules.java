package io.farfrontier.palemirror.frontier.v3.model.work;

/** Balance of the common choice: how close a date makes work urgent, how long reserve work may wait,
 * and how many field cells one farmer reserves at a time. */
public record WorkRules(long urgentTicks, long patienceTicks, int fieldShare) {
    public WorkRules {
        if (urgentTicks < 0 || patienceTicks < 1 || fieldShare < 1) throw new IllegalArgumentException("invalid work choice rules");
    }
    public String canonicalText() { return "commonWork=" + urgentTicks + ":" + patienceTicks + ":" + fieldShare; }
}
