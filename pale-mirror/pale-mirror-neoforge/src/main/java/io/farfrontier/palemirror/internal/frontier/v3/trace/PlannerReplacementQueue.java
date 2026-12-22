package io.farfrontier.palemirror.internal.frontier.v3.trace;

import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import java.lang.management.ManagementFactory;
import java.nio.file.*;
import java.util.*;

/** Round-robin detached requests. One yield per request per round, with the
 * same CPU allowance and heap for both engines. No live dispatcher or owner. */
public final class PlannerReplacementQueue {
    private PlannerReplacementQueue() {}
    private static final class Task {
        final String input;
        final PortfolioEngineEvidence.Run run;
        long cpu, firstChecked = -1, firstUseful = -1, lastEnd, maxWait, maxStep;
        int advances;
        Task(String input, PortfolioEngineEvidence.Run run, long submitted) { this.input = input; this.run = run; lastEnd = submitted; }
    }
    record Row(String input, long cpuNanos, long firstCheckedWallNanos, long firstUsefulWallNanos, long maxWaitNanos,
               long maxStepNanos, int advances, boolean complete, PortfolioEngineEvidence.Review review, List<Long> vector) {}
    record Report(String engine, int requests, int rounds, long wallNanos, long heapPeakBytes, List<Row> rows) {}
    public static void main(String[] args) throws Exception {
        if (args.length != 5) throw new IllegalArgumentException("INPUT_LIST ENGINE WIDTH CPU_MS OUTPUT");
        var engine = PortfolioEngineEvidence.Engine.valueOf(args[1]);
        int width = Integer.parseInt(args[2]); long cpuLimit = Long.parseLong(args[3]) * 1_000_000L;
        var thread = ManagementFactory.getThreadMXBean(); var runtime = Runtime.getRuntime();
        String warmPath = System.getenv("PLANNER_WARMUP_INPUT");
        if (warmPath != null && !warmPath.isBlank()) {
            var warm = ProductionChoiceJson.read(Path.of(warmPath));
            PlannerReplacementReplay.run(warm.query(), engine, new PortfolioEngineEvidence.Limits(warm.workLimit(), width, 256, 48000), 250_000_000L, 256);
        }
        var tasks = new ArrayList<Task>();
        for (String path : Files.readAllLines(Path.of(args[0]))) {
            if (path.isBlank()) continue;
            var input = ProductionChoiceJson.read(Path.of(path));
            tasks.add(new Task(path, PortfolioEngineEvidence.create(engine, input.query(),
                    new PortfolioEngineEvidence.Limits(input.workLimit(), width, 12000, 384000)), 0));
        }
        long submitted = System.nanoTime();
        tasks.forEach(task -> task.lastEnd = submitted);
        long heap = runtime.totalMemory() - runtime.freeMemory();
        int rounds = 0;
        while (tasks.stream().anyMatch(task -> !task.run.complete() && task.cpu < cpuLimit && task.advances < 12000)) {
            rounds++;
            for (var task : tasks) {
                if (task.run.complete() || task.cpu >= cpuLimit || task.advances >= 12000) continue;
                long start = System.nanoTime(), cpu = thread.getCurrentThreadCpuTime();
                task.maxWait = Math.max(task.maxWait, start - task.lastEnd);
                task.run.advance(); task.advances++;
                task.cpu += thread.getCurrentThreadCpuTime() - cpu;
                task.lastEnd = System.nanoTime(); task.maxStep = Math.max(task.maxStep, task.lastEnd - start);
                var checkpoint = task.run.checkpoint().orElse(null);
                if (checkpoint != null && checkpoint.commonWitness()) {
                    if (task.firstChecked < 0) task.firstChecked = task.lastEnd - submitted;
                    if (task.firstUseful < 0 && checkpoint.alternatives().get(checkpoint.selected()).allocation().quantities().values().stream().anyMatch(n -> n > 0))
                        task.firstUseful = task.lastEnd - submitted;
                }
                heap = Math.max(heap, runtime.totalMemory() - runtime.freeMemory());
            }
        }
        var rows = tasks.stream().map(task -> {
            var checkpoint = task.run.checkpoint().orElse(null);
            var selected = checkpoint == null ? null : checkpoint.alternatives().get(checkpoint.selected());
            var vector = selected == null ? List.<Long>of() : List.of(selected.feasible() ? 1L : 0L, selected.earlyService(), selected.essentialService(), selected.capabilityService(), selected.continuityService(), selected.score());
            return new Row(task.input, task.cpu, task.firstChecked, task.firstUseful, task.maxWait, task.maxStep, task.advances, task.run.complete(), task.run.review(), vector);
        }).toList();
        var report = new Report(engine.name(), tasks.size(), rounds, System.nanoTime() - submitted, heap, rows);
        ProductionChoiceJson.write(Path.of(args[4]), ProductionChoiceJson.MAX_BYTES, report);
    }
}
