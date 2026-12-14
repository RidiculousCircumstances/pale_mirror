package io.farfrontier.palemirror.frontier.v3.model.supply;

import com.google.ortools.sat.*;
import io.farfrontier.palemirror.frontier.v3.model.SettlementDailySchedule;
import java.util.*;

/** Necessary dated shared-work capacity. CP-SAT owns optimization; this adds
 * valid energy inequalities, not an executor or an indivisible task schedule. */
final class CpSatLabourEnvelope {
    private record Contribution(IntVar start, IntVar end, IntVar use) { }
    private record Available(String worker, int time) { }
    private record Clip(int time, long until) { }
    private final CpModel model;
    private final Optional<LabourCalendar> calendar;
    private final Map<String, Long> budgets;
    private final Map<String, List<ProductionChainAllocation.Absence>> absences = new HashMap<>();
    private final Map<String, List<Contribution>> contributions = new TreeMap<>();
    private final Map<Integer, IntVar> scheduled = new HashMap<>();
    private final Map<Available, IntVar> available = new HashMap<>();
    private final Map<Clip, IntVar> clipped = new HashMap<>();
    private final Map<String, Set<List<Integer>>> cuts = new HashMap<>();
    private int sequence, datedTerms;
    // Same order of retained constraint budget as the existing material-flow model.
    private static final int MAX_DATED_TERMS = 32768;

    CpSatLabourEnvelope(CpModel model, Optional<LabourCalendar> calendar, Map<String, Long> budgets,
            Map<String, List<ProductionChainAllocation.Absence>> absences) {
        this.model = model; this.calendar = calendar; this.budgets = budgets;
        absences.forEach((worker, dates) -> this.absences.put(worker, LabourCalendar.union(dates)));
    }
    void add(String worker, IntVar start, IntVar end, IntVar use) {
        contributions.computeIfAbsent(worker, ignored -> new ArrayList<>()).add(new Contribution(start, end, use));
        model.addLessOrEqual(use, LinearExpr.newBuilder().add(available(worker, end)).addTerm(available(worker, start), -1));
    }
    void seed(long horizon) {
        contributions.forEach((worker, rows) -> {
            var sum = LinearExpr.newBuilder(); rows.forEach(row -> sum.add(row.use()));
            model.addLessOrEqual(sum, capacity(worker, horizon));
        });
    }
    /** Diagnostic companion to the frozen CP model. The protobuf alone omits
     * the worker/window associations used by subsequent separation rounds. */
    String snapshot() {
        var facts = new Properties(); facts.setProperty("version", "1");
        facts.setProperty("datedTerms", Integer.toString(datedTerms)); facts.setProperty("sequence", Integer.toString(sequence));
        if (calendar.isPresent()) {
            var value = calendar.orElseThrow(); var segments = value.schedule().segments();
            facts.setProperty("calendar.phase", Long.toString(value.phase()));
            facts.setProperty("calendar.dayTicks", Integer.toString(value.schedule().dayTicks()));
            facts.setProperty("calendar.segments", Integer.toString(segments.size()));
            for (int i = 0; i < segments.size(); i++) {
                var segment = segments.get(i);
                facts.setProperty("calendar.segment." + i, segment.startInclusive() + "," + segment.endExclusive() + "," + segment.window().name());
            }
        }
        facts.setProperty("workers", Integer.toString(contributions.size())); int worker = 0;
        for (var entry : contributions.entrySet()) {
            String prefix = "worker." + worker++ + ".";
            facts.setProperty(prefix + "id", entry.getKey());
            facts.setProperty(prefix + "budget", Long.toString(budgets.getOrDefault(entry.getKey(), 0L)));
            var dates = absences.getOrDefault(entry.getKey(), List.of()); facts.setProperty(prefix + "absences", Integer.toString(dates.size()));
            for (int i = 0; i < dates.size(); i++) facts.setProperty(prefix + "absence." + i, dates.get(i).from() + "," + dates.get(i).until());
            var rows = entry.getValue(); facts.setProperty(prefix + "rows", Integer.toString(rows.size()));
            for (int i = 0; i < rows.size(); i++) {
                var row = rows.get(i); facts.setProperty(prefix + "row." + i, row.start().getIndex() + "," + row.end().getIndex() + "," + row.use().getIndex());
            }
        }
        scheduled.forEach((time, value) -> facts.setProperty("cache.scheduled." + time, Integer.toString(value.getIndex())));
        int index = 0;
        for (var entry : available.entrySet()) facts.setProperty("cache.available." + index++,
                Base64.getEncoder().encodeToString(entry.getKey().worker().getBytes(java.nio.charset.StandardCharsets.UTF_8))
                    + "," + entry.getKey().time() + "," + entry.getValue().getIndex());
        index = 0;
        for (var entry : clipped.entrySet()) facts.setProperty("cache.clipped." + index++,
                entry.getKey().time() + "," + entry.getKey().until() + "," + entry.getValue().getIndex());
        index = 0;
        for (var entry : cuts.entrySet()) for (var cut : entry.getValue()) facts.setProperty("cut." + index++,
                Base64.getEncoder().encodeToString(entry.getKey().getBytes(java.nio.charset.StandardCharsets.UTF_8)) + ","
                    + cut.stream().map(Object::toString).collect(java.util.stream.Collectors.joining(",")));
        var out = new java.io.StringWriter();
        try { facts.store(out, "Frozen production labour envelope; diagnostic only"); }
        catch (java.io.IOException impossible) { throw new java.io.UncheckedIOException(impossible); }
        return out.toString();
    }
    /** Separate a violated shared-service window from the current candidate.
     * The stronger subset inequality uses variable start/end dates, avoiding
     * a one-tick ladder of fixed-date solves during date minimization. */
    boolean refine(CpSolver solver) {
        record Observed(Contribution row, long start, long end, long use) { }
        boolean changed = false;
        for (var entry : contributions.entrySet()) {
            var rows = entry.getValue().stream().map(row -> new Observed(row, solver.value(row.start()), solver.value(row.end()), solver.value(row.use())))
                    .filter(row -> row.use() > 0).sorted(Comparator.comparingLong(Observed::end)).toList();
            var starts = rows.stream().map(Observed::start).distinct().sorted().toList();
            boolean refined = false;
            for (var from : starts) {
                long used = 0; var subset = new ArrayList<Contribution>();
                long before = availableUntil(entry.getKey(), from);
                for (var row : rows) if (row.start() >= from) {
                    used = Math.addExact(used, row.use()); subset.add(row.row());
                    if (used > availableUntil(entry.getKey(), row.end()) - before) {
                        constrain(entry.getKey(), subset); changed = true; refined = true; break;
                    }
                }
                if (refined) break; // One strongest first violation per worker, then yield.
            }
        }
        return changed;
    }
    private long availableUntil(String worker, long until) {
        return LabourCalendar.availableUntil(calendar, absences.getOrDefault(worker, List.of()), until);
    }
    private long capacity(String worker, long until) { return Math.min(budgets.getOrDefault(worker, 0L), availableUntil(worker, until)); }
    private void constrain(String worker, List<Contribution> subset) {
        var key = subset.stream().map(row -> row.use().getIndex()).sorted().toList();
        if (!cuts.computeIfAbsent(worker, ignored -> new HashSet<>()).add(key)) throw new IllegalStateException("solver violated retained labour subset");
        datedTerms = Math.addExact(datedTerms, subset.size());
        if (datedTerms > MAX_DATED_TERMS) throw new ProductionPlanningIncomplete("dated labour envelope exceeds retained model capacity");
        long maximum = subset.stream().mapToLong(row -> row.end().getDomain().max()).max().orElseThrow();
        var from = integer(maximum, "subset-start"); var until = integer(maximum, "subset-end");
        model.addMinEquality(from, subset.stream().map(Contribution::start).toArray(LinearArgument[]::new));
        model.addMaxEquality(until, subset.stream().map(Contribution::end).toArray(LinearArgument[]::new));
        var sum = LinearExpr.newBuilder(); subset.forEach(row -> sum.add(row.use()));
        model.addLessOrEqual(sum, LinearExpr.newBuilder().add(available(worker, until)).addTerm(available(worker, from), -1));
    }
    private IntVar integer(long maximum, String name) { return model.newIntVar(0, maximum, "labour:" + name + ":" + sequence++); }
    private IntVar clipped(IntVar time, long until) {
        if (time.getDomain().max() <= until) return time;
        var key = new Clip(time.getIndex(), until); var retained = clipped.get(key); if (retained != null) return retained;
        var value = integer(until, "clip"); model.addMinEquality(value, new LinearArgument[]{time, model.newConstant(until)});
        clipped.put(key, value); return value;
    }
    private IntVar available(String worker, IntVar time) {
        var dates = absences.getOrDefault(worker, List.of()); if (dates.isEmpty()) return scheduled(time);
        var key = new Available(worker, time.getIndex()); var retained = available.get(key); if (retained != null) return retained;
        var sum = LinearExpr.newBuilder().add(scheduled(time));
        for (var date : dates) {
            sum.addTerm(scheduled(clipped(time, date.until())), -1);
            sum.add(scheduled(clipped(time, date.from())));
        }
        var value = integer(time.getDomain().max(), "available"); model.addEquality(value, sum);
        available.put(key, value); return value;
    }
    private IntVar scheduled(IntVar time) {
        if (calendar.isEmpty()) return time;
        if (time.getDomain().min() == time.getDomain().max()) return model.newConstant(calendar.orElseThrow().workUntil(time.getDomain().min()));
        var retained = scheduled.get(time.getIndex()); if (retained != null) return retained;
        var clock = calendar.orElseThrow(); var schedule = clock.schedule(); long maximum = time.getDomain().max();
        var absolute = integer(Math.addExact(maximum, clock.phase()), "absolute");
        model.addEquality(absolute, LinearExpr.affine(time, 1, clock.phase()));
        var days = integer((maximum + clock.phase()) / schedule.dayTicks(), "days");
        var remainder = integer(schedule.dayTicks() - 1, "phase");
        model.addDivisionEquality(days, absolute, model.newConstant(schedule.dayTicks()));
        model.addModuloEquality(remainder, absolute, model.newConstant(schedule.dayTicks()));
        var sum = LinearExpr.newBuilder().addTerm(days, schedule.workTicksPerDay())
                .add(-schedule.workTicksBetween(0, clock.phase()));
        for (var segment : schedule.segments()) if (segment.window() == SettlementDailySchedule.Window.WORK) {
            var after = integer(schedule.dayTicks(), "after-window-start");
            model.addMaxEquality(after, new LinearArgument[]{model.newConstant(0), LinearExpr.affine(remainder, 1, -segment.startInclusive())});
            var work = integer(segment.endExclusive() - segment.startInclusive(), "window-work");
            model.addMinEquality(work, new LinearArgument[]{after, model.newConstant(segment.endExclusive() - segment.startInclusive())});
            sum.add(work);
        }
        var value = integer(maximum, "scheduled"); model.addEquality(value, sum); scheduled.put(time.getIndex(), value); return value;
    }
}
