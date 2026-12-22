package io.farfrontier.palemirror.internal.frontier.v3.trace;

import com.google.gson.*;
import com.google.gson.reflect.TypeToken;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import java.lang.management.ManagementFactory;
import java.nio.file.*;
import java.util.*;

/** Detached timed replay of exactly the same typed query for either engine. No
 * engine can open a world, player session, database or publication port. */
public final class PlannerReplacementReplay {
    private PlannerReplacementReplay() {}
    record Metrics(long cpuNanos, long wallNanos, long heapBytes, long maxStepNanos, int steps) {}
    record Observation(Metrics metrics, PortfolioEngineEvidence.Review review,
                       ProductionPortfolioChoice.Result result) {}
    record Yield(String phase, long work, long validationWork, int open, int dropped, boolean oldTail,
                 String assessment, List<Long> vector) {}
    record Report(String engine, int width, boolean complete, String stop, Observation first,
                  Observation firstUseful, Observation last, List<Yield> yields, boolean inputUnchanged, List<PortfolioFrameFacts.Frame> facts) {}
    private static Observation observe(PortfolioEngineEvidence.Run run, long startCpu, long startWall, long heap, long maxStep, int advances) {
        return new Observation(new Metrics(ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime() - startCpu,
                System.nanoTime() - startWall, heap, maxStep, advances), run.review(), run.checkpoint().orElse(null));
    }
    public static Report run(Object query, PortfolioEngineEvidence.Engine engine, PortfolioEngineEvidence.Limits limits,
                             long cpuLimitNanos, int maxYields) {
        var before = ProductionChoiceJson.JSON.toJsonTree(query);
        var thread = ManagementFactory.getThreadMXBean();
        if (!thread.isCurrentThreadCpuTimeSupported()) throw new IllegalStateException("CPU measurement unsupported");
        var runtime = Runtime.getRuntime();
        long cpu = thread.getCurrentThreadCpuTime(), wall = System.nanoTime(), peak = runtime.totalMemory() - runtime.freeMemory(), maxStep = 0;
        var run = PortfolioEngineEvidence.create(engine, query, limits);
        Observation first = null, firstUseful = null;
        var yields = new ArrayList<Yield>();
        int advances = 0;
        while (!run.complete() && advances < maxYields && thread.getCurrentThreadCpuTime() - cpu < cpuLimitNanos) {
            long start = System.nanoTime();
            run.advance(); advances++;
            maxStep = Math.max(maxStep, System.nanoTime() - start);
            peak = Math.max(peak, runtime.totalMemory() - runtime.freeMemory());
            var review = run.review();
            var checkpoint = run.checkpoint().orElse(null);
            var vector = checkpoint == null ? List.<Long>of() : vector(checkpoint);
            yields.add(new Yield(review.phase(), review.work(), review.validationWork(), review.open(), review.dropped(), review.oldTail(),
                    checkpoint == null ? "PENDING" : checkpoint.assessment().name(), vector));
            if (first == null && run.checkpoint().filter(ProductionPortfolioChoice.Result::commonWitness).isPresent())
                first = observe(run, cpu, wall, peak, maxStep, advances);
            if (firstUseful == null && checkpoint != null && checkpoint.commonWitness()
                    && checkpoint.alternatives().get(checkpoint.selected()).allocation().quantities().values().stream().anyMatch(n -> n > 0))
                firstUseful = observe(run, cpu, wall, peak, maxStep, advances);
        }
        var last = observe(run, cpu, wall, peak, maxStep, advances);
        boolean unchanged = before.equals(ProductionChoiceJson.JSON.toJsonTree(query));
        String stop = run.complete() ? run.review().phase() : advances >= maxYields ? "YIELD_LIMIT" : "CPU_LIMIT";
        return new Report(engine.name(), limits.width(), run.complete(), stop, first, firstUseful, last, yields, unchanged, PortfolioFrameFacts.analyze(query));
    }
    private static List<Long> vector(ProductionPortfolioChoice.Result result) {
        var value = result.alternatives().get(result.selected());
        return List.of(value.feasible() ? 1L : 0L, value.earlyService(), value.essentialService(), value.capabilityService(), value.continuityService(), value.score());
    }
    public static void main(String[] args) throws Exception {
        if (args.length != 7 && args.length != 8) throw new IllegalArgumentException("INPUT ENGINE WIDTH CPU_MS ADVANCES WORK OUTPUT [OCCUPATIONS_JSON]");
        var input = ProductionChoiceJson.read(Path.of(args[0]));
        var engine = PortfolioEngineEvidence.Engine.valueOf(args[1]);
        int width = Integer.parseInt(args[2]), advances = Integer.parseInt(args[4]);
        var limits = new PortfolioEngineEvidence.Limits(input.workLimit(), width, advances, Long.parseLong(args[5]),
                "1".equals(System.getenv("PLANNER_TRACE_ASSIGNMENTS")));
        String warmup = System.getenv("PLANNER_WARMUP_INPUT");
        if (warmup != null && !warmup.isBlank()) {
            var warm = ProductionChoiceJson.read(Path.of(warmup));
            run(warm.query(), engine, new PortfolioEngineEvidence.Limits(warm.workLimit(), width, 256, 48000), 250_000_000L, 256);
        }
        Object query = input.query();
        if (args.length == 8) {
            Map<String, LocalHaul.SourceOccupation> occupations = ProductionChoiceJson.JSON.fromJson(Files.readString(Path.of(args[7])),
                    new TypeToken<Map<String, LocalHaul.SourceOccupation>>() {}.getType());
            query = PortfolioEngineEvidence.withOccupations(query, occupations);
        }
        String sensitivity = System.getenv("PLANNER_DELIVERY_SPEED_MULTIPLIER");
        if (sensitivity != null && !sensitivity.isBlank()) query = PortfolioEngineEvidence.withDeliverySpeed(query, Double.parseDouble(sensitivity));
        var report = run(query, engine, limits, Long.parseLong(args[3]) * 1_000_000L, advances);
        ProductionChoiceJson.write(Path.of(args[6]), ProductionChoiceJson.MAX_BYTES, report);
        System.out.println(ProductionChoiceJson.JSON.toJson(report.last().metrics()));
    }
}
