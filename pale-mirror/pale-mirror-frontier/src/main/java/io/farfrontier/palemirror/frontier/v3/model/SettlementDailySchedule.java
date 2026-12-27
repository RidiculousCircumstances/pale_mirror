package io.farfrontier.palemirror.frontier.v3.model;

import java.util.List;
import java.util.Objects;

/** Immutable settlement preference windows; arbitration, not the timetable, selects the current activity.
 * Where people sleep by need there is no common shift: the windows then only tell planners when work is to be
 * expected, and how much of an open hour goes to it once meals and leisure are taken out. */
public record SettlementDailySchedule(int dayTicks, List<Segment> segments, int workPermille) {
    private static final int WHOLE = 1_000;
    public enum Window { WORK, FREE, SLEEP }

    public record Segment(int startInclusive, int endExclusive, Window window) {
        public Segment {
            Objects.requireNonNull(window, "schedule window");
            if (startInclusive < 0 || endExclusive <= startInclusive) {
                throw new IllegalArgumentException("schedule segment must have positive duration");
            }
        }
    }

    public SettlementDailySchedule(int dayTicks, List<Segment> segments) { this(dayTicks, segments, WHOLE); }
    public SettlementDailySchedule {
        if (workPermille < 1 || workPermille > WHOLE || workPermille != WHOLE && segments.stream().noneMatch(segment -> segment.window() == Window.SLEEP))
            throw new IllegalArgumentException("only a schedule with sleep expects part-time work");
        segments = List.copyOf(Objects.requireNonNull(segments, "schedule segments"));
        if (dayTicks < 2 || segments.size() < 2 || segments.size() > 48
                || segments.getFirst().startInclusive() != 0
                || segments.getLast().endExclusive() != dayTicks) {
            throw new IllegalArgumentException("daily schedule needs bounded work and free coverage");
        }
        for (int index = 1; index < segments.size(); index++) {
            Segment before = segments.get(index - 1), after = segments.get(index);
            if (before.endExclusive() != after.startInclusive() || before.window() == after.window()) {
                throw new IllegalArgumentException("daily schedule segments must be contiguous alternating windows");
            }
        }
    }

    public static SettlementDailySchedule initial() {
        return from(FrontierRuleset.ResidentLife.initial());
    }

    public static SettlementDailySchedule from(FrontierRuleset.ResidentLife rules) {
        Objects.requireNonNull(rules, "resident life rules");
        if (rules.rest().isEmpty()) return new SettlementDailySchedule(rules.dayTicks(), List.of(
                new Segment(0, rules.workTicks(), Window.WORK),
                new Segment(rules.workTicks(), rules.dayTicks(), Window.FREE)));
        var rest = rules.rest().orElseThrow(); int wake = rest.sleepStartTick() + rest.sleepTicks();
        var segments = new java.util.ArrayList<>(List.of(new Segment(0, rest.sleepStartTick(), Window.WORK), new Segment(rest.sleepStartTick(), wake, Window.SLEEP)));
        if (wake < rules.dayTicks()) segments.add(new Segment(wake, rules.dayTicks(), Window.WORK));
        return new SettlementDailySchedule(rules.dayTicks(), segments, Math.toIntExact((long) rules.workTicks() * WHOLE / (rules.dayTicks() - rest.sleepTicks())));
    }

    /** Whether the settlement as a whole starts ordinary work now. Where each person sleeps by need it never closes;
     * who is fit to take a task is then answered for that person. */
    public boolean admitsWork(long canonicalTick) { return byNeed() || windowAt(canonicalTick) == Window.WORK; }
    private boolean byNeed() { return segments.stream().anyMatch(segment -> segment.window() == Window.SLEEP); }

    public Window windowAt(long canonicalTick) {
        int offset = calendar().at(canonicalTick).tickOfDay();
        for (Segment segment : segments) if (offset < segment.endExclusive()) return segment.window();
        throw new IllegalStateException("validated schedule omitted its day tail");
    }

    public long nextWindowBoundaryAfter(long canonicalTick) {
        var reading = calendar().at(canonicalTick);
        long dayStart = reading.dayStart();
        int offset = reading.tickOfDay();
        for (Segment segment : segments) if (offset < segment.endExclusive()) {
            return Math.addExact(dayStart, segment.endExclusive());
        }
        throw new IllegalStateException("validated schedule omitted its day tail");
    }

    /** The given instant during a shift, otherwise the start of the next one. Several other windows may lie between. */
    public long workStart(long canonicalTick) {
        long tick = canonicalTick;
        while (windowAt(tick) != Window.WORK) tick = nextWindowBoundaryAfter(tick);
        return tick;
    }

    public long workTicksPerDay() { return expected(openTicksPerDay()); }
    private long expected(long openTicks) { return Math.multiplyExact(openTicks, workPermille) / WHOLE; }
    private long openTicksPerDay() {
        long work=0;
        for(int i=0;i<segments.size();i++) {
            var segment=segments.get(i);
            if(segment.window()==Window.WORK)work+=segment.endExclusive()-segment.startInclusive();
        }
        return work;
    }

    /** Scheduled labour unavailable while a worker is away; bounded by one day scan. */
    public long workTicksBetween(long start, long duration) {
        if (start < 0 || duration < 0) throw new IllegalArgumentException("negative work interval");
        long result = Math.multiplyExact(duration / dayTicks, openTicksPerDay());
        long remaining = duration % dayTicks;
        long at = start % dayTicks;
        while (remaining > 0) {
            long boundary = nextWindowBoundaryAfter(at);
            long span = Math.min(remaining, boundary - at);
            if (windowAt(at) == Window.WORK) result = Math.addExact(result, span);
            remaining -= span; at = (at + span) % dayTicks;
        }
        return expected(result);
    }

    /** Earliest canonical instant after the requested amount of scheduled work. */
    public long workCompletionTick(long canonicalTick, long workTicks) {
        if (canonicalTick < 0 || workTicks < 0) throw new IllegalArgumentException("negative work forecast");
        if (workTicks == 0) return canonicalTick;
        long daily = openTicksPerDay(), open = Math.ceilDiv(Math.multiplyExact(workTicks, (long) WHOLE), workPermille);
        // Any whole day from this phase contains the same amount of work.
        // Leave the final day's work to the segment scan for its exact boundary.
        long wholeDays = (open - 1) / daily;
        long tick = Math.addExact(canonicalTick, Math.multiplyExact(wholeDays, dayTicks));
        long remaining = open - wholeDays * daily;
        while (true) {
            long boundary = nextWindowBoundaryAfter(tick);
            if (windowAt(tick) == Window.WORK) {
                long span = boundary - tick;
                if (remaining <= span) return Math.addExact(tick, remaining);
                remaining -= span;
            }
            tick = boundary;
        }
    }

    public io.farfrontier.palemirror.frontier.v3.time.SimulationCalendar calendar() {
        return new io.farfrontier.palemirror.frontier.v3.time.SimulationCalendar(dayTicks);
    }
}
