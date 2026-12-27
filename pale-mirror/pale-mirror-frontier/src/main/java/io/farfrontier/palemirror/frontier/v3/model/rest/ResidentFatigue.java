package io.farfrontier.palemirror.frontier.v3.model.rest;

import java.util.Objects;

/** How rested one person is, dated in canonical time. Like nutrition it is evaluated over whole intervals, so a
 * night far from any player costs one calculation. It owns no bed, activity or body. */
public record ResidentFatigue(int restUnits, long evaluatedTick, long remainder, Mode mode) {
    public enum Mode {
        AWAKE(1), IN_BED(2), ON_FLOOR(3);
        private final int tag; Mode(int tag) { this.tag = tag; }
        public int wireTag() { return tag; }
        public boolean asleep() { return this != AWAKE; }
        public static Mode fromWireTag(int tag) {
            for (var value : values()) if (value.tag == tag) return value;
            throw new IllegalArgumentException("unknown fatigue mode");
        }
    }
    public enum Level { RESTED, TIRED, VERY_TIRED, EXHAUSTED }
    private static final long SCALE = 1_000L;

    public ResidentFatigue {
        Objects.requireNonNull(mode);
        if (restUnits < 0 || evaluatedTick < 0 || remainder < 0) throw new IllegalArgumentException("invalid fatigue state");
    }
    public static ResidentFatigue rested(long tick, RestRules rules) { return new ResidentFatigue(rules.capacityUnits(), tick, 0, Mode.AWAKE); }

    public ResidentFatigue through(long tick, RestRules rules) {
        if (tick < evaluatedTick) throw new IllegalArgumentException("fatigue cannot move backwards");
        if (restUnits > rules.capacityUnits()) throw new IllegalArgumentException("fatigue exceeds its rules");
        long unit = unit(rules), total = Math.addExact(remainder, Math.multiplyExact(tick - evaluatedTick, rate(rules)));
        long whole = total / unit;
        long next = mode.asleep() ? Math.min(rules.capacityUnits(), restUnits + whole) : Math.max(0, restUnits - whole);
        // Neither a full nor an empty reserve keeps an imaginary surplus or debt.
        boolean bound = next == (mode.asleep() ? rules.capacityUnits() : 0);
        return new ResidentFatigue((int) next, tick, bound ? 0 : total % unit, mode);
    }
    /** Settles the elapsed interval in its own mode before the next one begins. */
    public ResidentFatigue changed(Mode next, long tick, RestRules rules) {
        var settled = through(tick, rules);
        return settled.mode == next ? settled : new ResidentFatigue(settled.restUnits, tick, 0, next);
    }
    public Level level(RestRules rules) {
        return restUnits == 0 ? Level.EXHAUSTED : restUnits < rules.veryTiredBelowUnits() ? Level.VERY_TIRED
                : restUnits < rules.tiredBelowUnits() ? Level.TIRED : Level.RESTED;
    }
    public boolean full(RestRules rules) { return restUnits >= rules.capacityUnits(); }
    /** The instant a sleeper is fully rested, or an awake person exhausted, if nothing changes. */
    public long boundTick(RestRules rules) {
        long units = mode.asleep() ? rules.capacityUnits() - restUnits : restUnits;
        return units == 0 ? evaluatedTick : Math.addExact(evaluatedTick,
                Math.ceilDiv(Math.subtractExact(Math.multiplyExact(units, unit(rules)), remainder), rate(rules)));
    }
    /** The first instant an awake person's reserve is below the given amount. */
    public long tickBelow(int units, RestRules rules) {
        if (mode.asleep() || units < 1) throw new IllegalArgumentException("only an awake person grows tired");
        long lost = Math.max(0, (long) restUnits - units + 1);
        return lost == 0 ? evaluatedTick : Math.addExact(evaluatedTick, Math.ceilDiv(Math.multiplyExact(lost, unit(rules)) - remainder, rate(rules)));
    }
    private long unit(RestRules rules) { return SCALE * (mode.asleep() ? rules.asleepTicksPerUnit() : rules.awakeTicksPerUnit()); }
    private long rate(RestRules rules) { return mode == Mode.ON_FLOOR ? rules.floorRecoveryPermille() : SCALE; }
}
