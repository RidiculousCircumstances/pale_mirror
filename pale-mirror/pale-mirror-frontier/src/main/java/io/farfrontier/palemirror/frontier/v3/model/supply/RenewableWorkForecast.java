package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;

/** Bounded capacity advice for independent renewable sources sharing one worker pool.
 * Preparation occupies workers, biological waiting does not. No assignment or stock authority. */
public final class RenewableWorkForecast {
    public record Source(int yield, long preparation, long harvest, long remainingGrowth, long fullGrowth,
                         long repeatPreparation, boolean planted, boolean renew, long preparationWear, long harvestWear) {
        public Source(int yield, long preparation, long harvest, long remainingGrowth, long fullGrowth,
                long repeatPreparation, boolean planted, boolean renew) {
            this(yield, preparation, harvest, remainingGrowth, fullGrowth, repeatPreparation, planted, renew, 0, 0);
        }
        public Source {
            if (yield < 1 || preparation < 0 || harvest < 1 || remainingGrowth < 0 || fullGrowth < 1
                    || repeatPreparation < 1 || preparationWear < 0 || harvestWear < 0) throw new IllegalArgumentException("invalid renewable source forecast");
        }
    }
    private record Task(int source, boolean harvest, long readyAt, long work) { }
    public record Forecast(List<SupplyPlanner.OutputRelease> releases, List<FiniteProductionCapacity.Limit> wear,
                           List<FiniteProductionCapacity.Limit> labour) {
        public Forecast { releases = List.copyOf(releases); wear = List.copyOf(wear); labour = List.copyOf(labour); }
    }
    private record Harvest(long completed, int source, int yield, long wear, long work) { }
    private record Input(List<Source> sources, int workers, long day, long dailyWork, long horizon) {
        Input { sources = List.copyOf(sources); }
    }
    /** One owner can retain its changing planning windows without evicting every
     * other owner's independent sources. Complete value inputs still fence hits. */
    public static final class Memo {
        private final io.farfrontier.palemirror.frontier.v3.model.BoundedValueMemo<Input,
                Forecast> forecasts;
        public Memo(int capacity) { forecasts = new io.farfrontier.palemirror.frontier.v3.model.BoundedValueMemo<>(capacity); }
        public List<SupplyPlanner.OutputRelease> assess(List<Source> sources, int workers, long day,
                long workPerDay, long horizon) {
            return forecast(sources, workers, day, workPerDay, horizon).releases();
        }
        public Forecast forecast(List<Source> sources, int workers, long day, long workPerDay, long horizon) {
            if (sources.size() > 4096 || workers < 1 || workers > 256 || day < 1 || workPerDay < 1
                    || workPerDay > day || horizon < 1) throw new IllegalArgumentException("invalid renewable work calendar");
            var input = new Input(sources, workers, day, workPerDay, horizon);
            return forecasts.get(input, () -> calculate(input.sources(), workers, day, workPerDay, horizon));
        }
    }
    private static final Memo FORECASTS = new Memo(32);
    public static List<SupplyPlanner.OutputRelease> assess(List<Source> sources, int workers, long day,
            long workPerDay, long horizon) {
        return FORECASTS.assess(sources, workers, day, workPerDay, horizon);
    }
    private static Forecast calculate(List<Source> sources, int workers, long day,
            long workPerDay, long horizon) {
        var waiting = new PriorityQueue<Task>(Comparator.comparingLong(Task::readyAt)
                .thenComparing(Task::harvest, Comparator.reverseOrder()).thenComparingInt(Task::source));
        var ready = new PriorityQueue<Task>(Comparator.comparing(Task::harvest, Comparator.reverseOrder())
                .thenComparingInt(Task::source));
        var free = new PriorityQueue<Long>();
        for (int i = 0; i < workers; i++) free.add(0L);
        for (int i = 0; i < sources.size(); i++) {
            var source = sources.get(i);
            waiting.add(new Task(i, source.planted(), source.planted() ? source.remainingGrowth() : 0,
                    source.planted() ? source.harvest() : source.preparation()));
        }
        var output = new TreeMap<Long, Integer>(); var harvested = new ArrayList<Harvest>();
        var firstHarvest = new boolean[sources.size()];
        var preparation = new long[sources.size()];
        // A truncated forecast is less capacity, never invented supply or an unbounded planning turn.
        for (int operation = 0; operation < 32768 && (!waiting.isEmpty() || !ready.isEmpty()); operation++) {
            long at = free.remove();
            if (ready.isEmpty() && !waiting.isEmpty()) at = Math.max(at, waiting.peek().readyAt());
            if (at >= horizon) break;
            while (!waiting.isEmpty() && waiting.peek().readyAt() <= at) ready.add(waiting.remove());
            var task = ready.remove(); var source = sources.get(task.source());
            long completed = finish(at, task.work(), day, workPerDay);
            free.add(completed);
            if (completed > horizon) continue;
            if (task.harvest()) {
                output.merge(completed, source.yield(), Math::addExact);
                harvested.add(new Harvest(completed, task.source(), source.yield(), Math.addExact(source.harvestWear(),
                        firstHarvest[task.source()] ? 0 : source.preparationWear()), Math.addExact(preparation[task.source()], task.work())));
                preparation[task.source()] = 0;
                firstHarvest[task.source()] = true;
                if (harvested.size() >= 4096) break;
                if (source.renew()) waiting.add(new Task(task.source(), false, completed, source.repeatPreparation()));
            } else {
                preparation[task.source()] = Math.addExact(preparation[task.source()], task.work());
                waiting.add(new Task(task.source(), true, Math.addExact(completed, source.fullGrowth()), source.harvest()));
            }
        }
        var result = new ArrayList<SupplyPlanner.OutputRelease>(); var limits = new ArrayList<FiniteProductionCapacity.Limit>();
        var labour = new ArrayList<FiniteProductionCapacity.Limit>();
        int total = 0; long worn = 0, worked = 0;
        // Keep each completed harvest prefix even when several workers finish
        // together. A one-item request must not spend both workers' tools.
        for (var harvest : harvested.stream().sorted(Comparator.comparingLong(Harvest::completed).thenComparingInt(Harvest::source)).toList()) {
            total = Math.addExact(total, harvest.yield()); worn = Math.addExact(worn, harvest.wear());
            limits.add(new FiniteProductionCapacity.Limit(total, worn));
            worked = Math.addExact(worked, harvest.work());
            labour.add(new FiniteProductionCapacity.Limit(total, worked));
        }
        total = 0;
        for (var release : output.entrySet()) {
            total = Math.addExact(total, release.getValue());
            result.add(new SupplyPlanner.OutputRelease(release.getKey(), total));
        }
        return new Forecast(result, limits, labour);
    }
    /** Pessimistic unknown phase: day's non-work time precedes its work window. */
    private static long finish(long at, long work, long day, long dailyWork) {
        if (work == 0) return at;
        long available = Math.addExact(Math.multiplyExact(at / day, dailyWork),
                Math.max(0, at % day - (day - dailyWork)));
        long target = Math.addExact(available, work);
        return Math.addExact(target, Math.multiplyExact(Math.ceilDiv(target, dailyWork), day - dailyWork));
    }
    private RenewableWorkForecast() { }
}
