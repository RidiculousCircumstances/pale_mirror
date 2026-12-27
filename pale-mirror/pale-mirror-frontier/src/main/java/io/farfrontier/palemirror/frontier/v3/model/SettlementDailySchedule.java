package io.farfrontier.palemirror.frontier.v3.model;

import java.util.List;
import java.util.Objects;

/** Immutable settlement preference windows; arbitration, not the timetable, selects the current activity. */
public record SettlementDailySchedule(int dayTicks, List<Segment> segments) {
    public enum Window { WORK, FREE, SLEEP }

    public record Segment(int startInclusive, int endExclusive, Window window) {
        public Segment {
            Objects.requireNonNull(window, "schedule window");
            if (startInclusive < 0 || endExclusive <= startInclusive) {
                throw new IllegalArgumentException("schedule segment must have positive duration");
            }
        }
    }

    public SettlementDailySchedule {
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
        var segments = new java.util.ArrayList<Segment>();
        segments.add(new Segment(0, rules.workTicks(), Window.WORK));
        int free = rules.workTicks();
        if (rules.rest().isPresent()) {
            var rest = rules.rest().orElseThrow();
            if (rest.sleepStartTick() > free) segments.add(new Segment(free, rest.sleepStartTick(), Window.FREE));
            free = rest.sleepStartTick() + rest.sleepTicks();
            segments.add(new Segment(rest.sleepStartTick(), free, Window.SLEEP));
        }
        if (free < rules.dayTicks()) segments.add(new Segment(free, rules.dayTicks(), Window.FREE));
        return new SettlementDailySchedule(rules.dayTicks(), segments);
    }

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

    public long workTicksPerDay() {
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
        long result = Math.multiplyExact(duration / dayTicks, workTicksPerDay());
        long remaining = duration % dayTicks;
        long at = start % dayTicks;
        while (remaining > 0) {
            long boundary = nextWindowBoundaryAfter(at);
            long span = Math.min(remaining, boundary - at);
            if (windowAt(at) == Window.WORK) result = Math.addExact(result, span);
            remaining -= span; at = (at + span) % dayTicks;
        }
        return result;
    }

    /** Earliest canonical instant after the requested amount of scheduled work. */
    public long workCompletionTick(long canonicalTick, long workTicks) {
        if (canonicalTick < 0 || workTicks < 0) throw new IllegalArgumentException("negative work forecast");
        if (workTicks == 0) return canonicalTick;
        long daily = workTicksPerDay();
        // Any whole day from this phase contains the same amount of work.
        // Leave the final day's work to the segment scan for its exact boundary.
        long wholeDays = (workTicks - 1) / daily;
        long tick = Math.addExact(canonicalTick, Math.multiplyExact(wholeDays, dayTicks));
        long remaining = workTicks - wholeDays * daily;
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
