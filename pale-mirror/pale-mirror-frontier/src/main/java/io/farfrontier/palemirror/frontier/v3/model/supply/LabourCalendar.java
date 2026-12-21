package io.farfrontier.palemirror.frontier.v3.model.supply;

import io.farfrontier.palemirror.frontier.v3.model.SettlementDailySchedule;
import java.util.*;

/** Captured relative work availability, shared by production and its valuations.
 * It neither assigns a worker nor occupies biological waiting time. */
public record LabourCalendar(SettlementDailySchedule schedule, long phase) {
    public LabourCalendar {
        Objects.requireNonNull(schedule);
        if (phase < 0 || phase >= schedule.dayTicks()) throw new IllegalArgumentException("invalid captured work phase");
    }
    public static LabourCalendar at(SettlementDailySchedule schedule, long tick) {
        if (tick < 0) throw new IllegalArgumentException("negative labour capture tick");
        return new LabourCalendar(schedule, tick % schedule.dayTicks());
    }
    /** FREE changes priority. Scoped work may move within the existing daily labour envelope. */
    public static long flexibleBudget(SettlementDailySchedule schedule, long horizon) {
        return Math.addExact(Math.multiplyExact(horizon / schedule.dayTicks(), schedule.workTicksPerDay()),
                Math.min(horizon % schedule.dayTicks(), schedule.workTicksPerDay()));
    }
    public long workUntil(long afterTicks) { return schedule.workTicksBetween(phase, afterTicks); }
    public static List<ProductionChainAllocation.Absence> union(List<ProductionChainAllocation.Absence> dates) {
        var result = new ArrayList<ProductionChainAllocation.Absence>();
        for (var date : dates.stream().sorted(Comparator.comparingLong(ProductionChainAllocation.Absence::from)).toList()) {
            if (result.isEmpty() || result.getLast().until() < date.from()) result.add(date);
            else {
                var before = result.removeLast();
                result.add(new ProductionChainAllocation.Absence(before.from(), Math.max(before.until(), date.until())));
            }
        }
        return List.copyOf(result);
    }
    public static long availableUntil(Optional<LabourCalendar> calendar, List<ProductionChainAllocation.Absence> union, long afterTicks) {
        if (afterTicks < 0) throw new IllegalArgumentException("negative labour prefix");
        long result = workUntil(calendar, afterTicks);
        for (var date : union) {
            long from = Math.min(afterTicks, date.from()), until = Math.min(afterTicks, date.until());
            result = Math.subtractExact(result, workUntil(calendar, until) - workUntil(calendar, from));
        }
        return result;
    }
    private static long workUntil(Optional<LabourCalendar> calendar, long ticks) {
        return calendar.map(value -> value.workUntil(ticks)).orElse(ticks);
    }
}
