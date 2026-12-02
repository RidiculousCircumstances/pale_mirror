package io.farfrontier.palemirror.frontier.v3.model;

import java.util.List;
import java.util.Objects;

/** Immutable settlement preference windows; arbitration, not the timetable, selects the current activity. */
public record SettlementDailySchedule(int dayTicks, List<Segment> segments) {
    public enum Window { WORK, FREE }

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
                || segments.getLast().endExclusive() != dayTicks
                || segments.stream().map(Segment::window).distinct().count() < 2) {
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
        return new SettlementDailySchedule(rules.dayTicks(), List.of(
                new Segment(0, rules.workTicks(), Window.WORK),
                new Segment(rules.workTicks(), rules.dayTicks(), Window.FREE)));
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

    public long workTicksPerDay() {
        return segments.stream().filter(segment -> segment.window() == Window.WORK)
                .mapToLong(segment -> segment.endExclusive() - segment.startInclusive()).sum();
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
