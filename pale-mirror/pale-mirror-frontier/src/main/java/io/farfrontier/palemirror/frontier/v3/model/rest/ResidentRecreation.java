package io.farfrontier.palemirror.frontier.v3.model.rest;

import java.util.Objects;

/** How much free time one person has had lately, dated in canonical time like fatigue. Sleep neither uses it up nor restores it. */
public record ResidentRecreation(int units, long evaluatedTick, long remainder, Mode mode) {
    public enum Mode {
        BUSY(1), AT_LEISURE(2), ASLEEP(3);
        private final int tag; Mode(int tag) { this.tag = tag; }
        public int wireTag() { return tag; }
        public static Mode fromWireTag(int tag) {
            for (var value : values()) if (value.tag == tag) return value;
            throw new IllegalArgumentException("unknown leisure mode");
        }
    }
    public ResidentRecreation {
        Objects.requireNonNull(mode);
        if (units < 0 || evaluatedTick < 0 || remainder < 0) throw new IllegalArgumentException("invalid leisure state");
    }
    public static ResidentRecreation full(long tick, LeisureRules rules) { return new ResidentRecreation(rules.capacityUnits(), tick, 0, Mode.BUSY); }

    public ResidentRecreation through(long tick, LeisureRules rules) {
        if (tick < evaluatedTick) throw new IllegalArgumentException("leisure cannot move backwards");
        if (units > rules.capacityUnits()) throw new IllegalArgumentException("leisure exceeds its rules");
        if (mode == Mode.ASLEEP) return new ResidentRecreation(units, tick, remainder, mode);
        long total = Math.addExact(remainder, tick - evaluatedTick), whole = total / ticksPerUnit(rules);
        boolean rising = mode == Mode.AT_LEISURE; long next = rising ? Math.min(rules.capacityUnits(), units + whole) : Math.max(0, units - whole);
        return new ResidentRecreation((int) next, tick, next == (rising ? rules.capacityUnits() : 0) ? 0 : total % ticksPerUnit(rules), mode);
    }
    /** Settles the elapsed interval in its own mode before the next one begins. */
    public ResidentRecreation changed(Mode next, long tick, LeisureRules rules) {
        var settled = through(tick, rules);
        return settled.mode == next ? settled : new ResidentRecreation(settled.units, tick, 0, next);
    }
    public boolean full(LeisureRules rules) { return units >= rules.capacityUnits(); }
    /** The instant someone at leisure has had enough. */
    public long fullTick(LeisureRules rules) {
        if (mode != Mode.AT_LEISURE) throw new IllegalArgumentException("only leisure restores leisure");
        return full(rules) ? evaluatedTick : evaluatedTick + (long) (rules.capacityUnits() - units) * ticksPerUnit(rules) - remainder;
    }
    /** The first instant a busy person has less than the given amount. */
    public long tickBelow(int amount, LeisureRules rules) {
        if (mode != Mode.BUSY || amount < 1) throw new IllegalArgumentException("only waking hours use up leisure");
        long lost = Math.max(0, (long) units - amount + 1);
        return lost == 0 ? evaluatedTick : evaluatedTick + lost * ticksPerUnit(rules) - remainder;
    }
    private long ticksPerUnit(LeisureRules rules) { return mode == Mode.AT_LEISURE ? rules.leisureTicksPerUnit() : rules.awakeTicksPerUnit(); }
}
