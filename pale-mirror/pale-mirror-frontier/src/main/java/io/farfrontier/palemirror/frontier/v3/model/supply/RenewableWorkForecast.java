package io.farfrontier.palemirror.frontier.v3.model.supply;

import io.farfrontier.palemirror.frontier.v3.model.SettlementDailySchedule;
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
                           List<FiniteProductionCapacity.Limit> labour, List<FiniteProductionCapacity.Limit> harvestWear,
                           List<FiniteProductionCapacity.Limit> bareLabour, Set<Integer> dispatched, Map<Integer, Integer> firstRecipe) {
        public Forecast { firstRecipe = Map.copyOf(firstRecipe); dispatched = Set.copyOf(dispatched); releases = List.copyOf(releases); wear = List.copyOf(wear); labour = List.copyOf(labour); harvestWear = List.copyOf(harvestWear); bareLabour = List.copyOf(bareLabour); }
    }
    private record Harvest(long completed, int source, int yield, long wear, long work, long bareWork) { }
    private record Input(List<Source> sources, List<Long> available, int equippedWorkers, long day, long dailyWork, long horizon,
                         Optional<SettlementDailySchedule> schedule, long tickOfDay) {
        Input {
            sources = List.copyOf(sources);
            available = List.copyOf(available);
            if (available.stream().anyMatch(at -> at < 0) || equippedWorkers < 1 || equippedWorkers > available.size()) throw new IllegalArgumentException("invalid field crew release");
        }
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
            return forecast(sources, workers, workers, day, workPerDay, horizon);
        }
        public Forecast forecast(List<Source> sources, int workers, int equippedWorkers, long day, long workPerDay, long horizon) {
            return forecast(new Input(sources, initial(workers), equippedWorkers, day, workPerDay, horizon, Optional.empty(), 0));
        }
        public Forecast forecast(List<Source> sources, int workers, SettlementDailySchedule schedule, long now, long horizon) {
            return forecast(sources, initial(workers), schedule, now, horizon);
        }
        private static List<Long> initial(int workers) {
            if (workers < 1 || workers > 256) throw new IllegalArgumentException("invalid field crew");
            return Collections.nCopies(workers, 0L);
        }
        public Forecast forecast(List<Source> sources, List<Long> available, SettlementDailySchedule schedule, long now, long horizon) {
            return forecast(sources, available, available.size(), schedule, now, horizon);
        }
        public Forecast forecast(List<Source> sources, int workers, int equippedWorkers, SettlementDailySchedule schedule, long now, long horizon) {
            return forecast(sources, initial(workers), equippedWorkers, schedule, now, horizon);
        }
        private Forecast forecast(List<Source> sources, List<Long> available, int equippedWorkers, SettlementDailySchedule schedule, long now, long horizon) {
            if (now < 0) throw new IllegalArgumentException("negative field assessment tick");
            return forecast(new Input(sources, available, equippedWorkers, schedule.dayTicks(), schedule.workTicksPerDay(), horizon,
                    Optional.of(schedule), now % schedule.dayTicks()));
        }
        private Forecast forecast(Input input) {
            if (input.sources().size() > 4096 || input.available().size() < 1 || input.available().size() > 256 || input.day() < 1 || input.dailyWork() < 1
                    || input.dailyWork() > input.day() || input.horizon() < 1) throw new IllegalArgumentException("invalid renewable work calendar");
            return forecasts.get(input, () -> calculate(input, null));
        }
    }
    private static final Memo FORECASTS = new Memo(32);
    public static List<SupplyPlanner.OutputRelease> assess(List<Source> sources, int workers, long day,
            long workPerDay, long horizon) {
        return FORECASTS.assess(sources, workers, day, workPerDay, horizon);
    }
    static Forecast delayed(EquipmentTimeline.Partition partition, LabourCalendar calendar, long available,
            BatchProductionPlanning.Budget budget) {
        var schedule = calendar.schedule();
        return calculate(new Input(partition.sources(), List.of(available), 1, schedule.dayTicks(), schedule.workTicksPerDay(),
                partition.horizon(), Optional.of(schedule), calendar.phase()), budget);
    }
    private static Forecast calculate(Input input, BatchProductionPlanning.Budget budget) {
        var sources = input.sources();
        long horizon = input.horizon();
        var waitingOrder = Comparator.comparingLong(Task::readyAt)
                .thenComparing(Task::harvest, Comparator.reverseOrder()).thenComparingInt(Task::source);
        var readyOrder = Comparator.comparing(Task::harvest, Comparator.reverseOrder()).thenComparingInt(Task::source);
        var waiting = new PriorityQueue<Task>(waitingOrder); var sowing = new PriorityQueue<Task>(waitingOrder);
        var ready = new PriorityQueue<Task>(readyOrder); var readySowing = new PriorityQueue<Task>(readyOrder);
        var dispatched = new HashSet<Integer>();
        record Worker(long at, int index) {}
        var free = new PriorityQueue<Worker>(Comparator.comparingLong(Worker::at).thenComparingInt(Worker::index));
        var sowers = new PriorityQueue<Worker>(free.comparator());
        for (int i = 0; i < input.available().size(); i++) (i < input.equippedWorkers() ? free : sowers).add(new Worker(input.available().get(i), i));
        for (int i = 0; i < sources.size(); i++) {
            var source = sources.get(i);
            if (source.planted() || source.preparation() == 0) {
                long maturity = source.planted() ? source.remainingGrowth() : source.fullGrowth();
                waiting.add(new Task(i, true, maturity, source.harvest()));
            } else {
                boolean equipment = source.preparationWear() > 0;
                (equipment ? waiting : sowing).add(new Task(i, false, 0, source.preparation()));
            }
        }
        var output = new TreeMap<Long, Integer>(); var harvested = new ArrayList<Harvest>();
        var firstRecipe = new TreeMap<Integer, Integer>();
        var firstHarvest = new boolean[sources.size()];
        var preparation = new long[sources.size()];
        var barePreparation = new long[sources.size()];
        // A truncated forecast is less capacity, never invented supply or an unbounded planning turn.
        long at = 0;
        for (int operation = 0; operation < 32768 && (!waiting.isEmpty() || !ready.isEmpty() || !sowing.isEmpty() || !readySowing.isEmpty()); operation++) {
            if (budget != null) budget.step();
            long sowAt = nextTask(sowing, readySowing, at);
            long equippedAt = workStart(input, Math.max(Math.max(at, free.element().at()), Math.min(sowAt, nextTask(waiting, ready, at))));
            long bareAt = sowers.isEmpty() ? Long.MAX_VALUE : workStart(input, Math.max(Math.max(at, sowers.element().at()), sowAt));
            // Tools are a capacity constraint for harvesting and tool-using
            // preparation. A bare worker may only consume ready sowing labour.
            boolean bare = bareAt < equippedAt;
            at = Math.min(bareAt, equippedAt);
            if (at >= horizon) break;
            var crew = bare ? sowers : free;
            var worker = crew.remove();
            while (!waiting.isEmpty() && waiting.peek().readyAt() <= at) ready.add(waiting.remove());
            while (!sowing.isEmpty() && sowing.peek().readyAt() <= at) readySowing.add(sowing.remove());
            var selected = bare || ready.isEmpty() || !readySowing.isEmpty() && readyOrder.compare(readySowing.element(), ready.element()) < 0 ? readySowing : ready;
            var task = selected.remove(); dispatched.add(task.source()); var source = sources.get(task.source());
            long completed = input.schedule().isPresent()
                    ? input.schedule().orElseThrow().workCompletionTick(Math.addExact(input.tickOfDay(), at), task.work()) - input.tickOfDay()
                    : finish(at, task.work(), input.day(), input.dailyWork());
            crew.add(new Worker(completed, worker.index()));
            if (completed > horizon) continue;
            if (task.harvest()) {
                output.merge(completed, source.yield(), Math::addExact);
                harvested.add(new Harvest(completed, task.source(), source.yield(), Math.addExact(source.harvestWear(),
                        firstHarvest[task.source()] ? 0 : source.preparationWear()), Math.addExact(preparation[task.source()], task.work()),
                        barePreparation[task.source()]));
                preparation[task.source()] = 0;
                barePreparation[task.source()] = 0;
                firstHarvest[task.source()] = true;
                if (harvested.size() >= 4096) break;
                if (source.renew()) sowing.add(new Task(task.source(), false, completed, source.repeatPreparation()));
            } else {
                preparation[task.source()] = Math.addExact(preparation[task.source()], task.work());
                if (bare) barePreparation[task.source()] = Math.addExact(barePreparation[task.source()], task.work());
                waiting.add(new Task(task.source(), true, Math.addExact(completed, source.fullGrowth()), source.harvest()));
            }
        }
        var result = new ArrayList<SupplyPlanner.OutputRelease>(); var limits = new ArrayList<FiniteProductionCapacity.Limit>();
        var labour = new ArrayList<FiniteProductionCapacity.Limit>();
        var bareLabour = new ArrayList<FiniteProductionCapacity.Limit>();
        var harvestWear = new ArrayList<FiniteProductionCapacity.Limit>();
        int total = 0; long worn = 0, worked = 0, bareWorked = 0, harvestWorn = 0;
        // Keep each completed harvest prefix even when several workers finish
        // together. A one-item request must not spend both workers' tools.
        for (var harvest : harvested.stream().sorted(Comparator.comparingLong(Harvest::completed).thenComparingInt(Harvest::source)).toList()) {
            firstRecipe.putIfAbsent(harvest.source(), total + 1);
            total = Math.addExact(total, harvest.yield()); worn = Math.addExact(worn, harvest.wear());
            limits.add(new FiniteProductionCapacity.Limit(total, worn));
            harvestWorn = Math.addExact(harvestWorn, sources.get(harvest.source()).harvestWear());
            harvestWear.add(new FiniteProductionCapacity.Limit(total, harvestWorn));
            worked = Math.addExact(worked, harvest.work());
            labour.add(new FiniteProductionCapacity.Limit(total, worked));
            bareWorked = Math.addExact(bareWorked, harvest.bareWork());
            bareLabour.add(new FiniteProductionCapacity.Limit(total, bareWorked));
        }
        total = 0;
        for (var release : output.entrySet()) {
            total = Math.addExact(total, release.getValue());
            result.add(new SupplyPlanner.OutputRelease(release.getKey(), total));
        }
        return new Forecast(result, limits, labour, harvestWear, bareLabour, dispatched, firstRecipe);
    }
    private static long nextTask(PriorityQueue<Task> waiting, PriorityQueue<Task> ready, long at) {
        return !ready.isEmpty() ? at : waiting.isEmpty() ? Long.MAX_VALUE : waiting.element().readyAt();
    }
    private static long workStart(Input input, long at) {
        if (at >= input.horizon()) return Long.MAX_VALUE;
        if (input.schedule().isPresent()) {
            var schedule = input.schedule().orElseThrow(); long tick = Math.addExact(input.tickOfDay(), at);
            return schedule.windowAt(tick) == SettlementDailySchedule.Window.WORK ? at : schedule.nextWindowBoundaryAfter(tick) - input.tickOfDay();
        }
        long idle = input.day() - input.dailyWork();
        return Math.addExact(at, Math.max(0, idle - at % input.day()));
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
