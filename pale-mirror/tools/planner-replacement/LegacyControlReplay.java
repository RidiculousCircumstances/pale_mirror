package io.farfrontier.palemirror.frontier.v3.model.supply;

import io.farfrontier.palemirror.internal.frontier.v3.trace.ProductionChoiceJson;
import java.lang.management.ManagementFactory;
import java.nio.file.*;
import java.util.*;

/** Compiled against the immutable game artifact, without candidate classes on the
 * classpath. Preserves the original calculation and continuation for the A control. */
public final class LegacyControlReplay {
    private LegacyControlReplay() {}
    private record Metrics(long cpuNanos, long wallNanos, long heapBytes, long maxStepNanos, int steps) {}
    private record Review(String phase, long work, long validationWork, int open, int dropped, int checked, int trials, boolean oldTail) {}
    private record Observation(Metrics metrics, Review review, ProductionPortfolioChoice.Result result) {}
    private record Report(String engine, int width, boolean complete, String stop, Observation first,
                          Observation firstUseful, Observation last, boolean inputUnchanged) {}
    private static Report run(ProductionPortfolioChoice.Query query, int work, long cpuLimit, int advances) {
        var before = ProductionChoiceJson.JSON.toJsonTree(query);
        var continuation = new ProductionPlanningContinuation();
        var calculation = new BatchPortfolioPlanning(query, work);
        var checkpoint = new ProductionPortfolioChoice.Result[1];
        var thread = ManagementFactory.getThreadMXBean(); var runtime = Runtime.getRuntime();
        long cpu = thread.getCurrentThreadCpuTime(), wall = System.nanoTime(), peak = runtime.totalMemory() - runtime.freeMemory(), maxStep = 0;
        Observation first = null, useful = null, last = null;
        int steps = 0; boolean complete = false;
        while (!complete && steps < advances && thread.getCurrentThreadCpuTime() - cpu < cpuLimit) {
            long start = System.nanoTime();
            var result = continuation.advance(() -> ProductionPlanningContinuation.evaluate(query, () -> calculation, value -> checkpoint[0] = value));
            if (result.isPresent()) { checkpoint[0] = result.get(); complete = true; }
            steps++; peak = Math.max(peak, runtime.totalMemory() - runtime.freeMemory()); maxStep = Math.max(maxStep, System.nanoTime() - start);
            var summary = continuation.summary();
            last = new Observation(new Metrics(thread.getCurrentThreadCpuTime() - cpu, System.nanoTime() - wall, peak, maxStep, steps),
                    new Review(calculation.nextPhase(), summary.work(), 0, 0, 0, 0, summary.trials(), calculation.tail() != null), checkpoint[0]);
            if (checkpoint[0] != null && checkpoint[0].commonWitness()) {
                if (first == null) first = last;
                if (useful == null && checkpoint[0].alternatives().get(checkpoint[0].selected()).allocation().quantities().values().stream().anyMatch(n -> n > 0)) useful = last;
            }
        }
        if (last == null) throw new IllegalStateException("control received no calculation time");
        return new Report("CONTROL", 1, complete, complete ? calculation.nextPhase() : steps >= advances ? "YIELD_LIMIT" : "CPU_LIMIT",
                first, useful, last, before.equals(ProductionChoiceJson.JSON.toJsonTree(query)));
    }
    public static void main(String[] args) throws Exception {
        var input = ProductionChoiceJson.read(Path.of(args[0]));
        String warmup = System.getenv("PLANNER_WARMUP_INPUT");
        if (warmup != null && !warmup.isBlank()) {
            var warm = ProductionChoiceJson.read(Path.of(warmup)); run((ProductionPortfolioChoice.Query)warm.query(), warm.workLimit(), 250_000_000L, 256);
        }
        var report = run((ProductionPortfolioChoice.Query)input.query(), input.workLimit(), Long.parseLong(args[3])*1_000_000L, Integer.parseInt(args[4]));
        ProductionChoiceJson.write(Path.of(args[6]), ProductionChoiceJson.MAX_BYTES, report);
        System.out.println(ProductionChoiceJson.JSON.toJson(report.last().metrics()));
    }
}
