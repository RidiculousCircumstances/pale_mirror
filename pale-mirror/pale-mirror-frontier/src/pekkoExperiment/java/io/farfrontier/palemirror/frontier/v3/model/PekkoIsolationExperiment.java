package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.lang.management.ManagementFactory;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** Bounded offline library evaluation. Neither a production domain-partition
 * migration nor native HOT, travel, autonomous-market or TPS acceptance. */
public final class PekkoIsolationExperiment {
    private static final com.sun.management.OperatingSystemMXBean OS =
            (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
    private static final int BATCHES = 256;

    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("usage: <retained snapshot> <new output directory>");
        var output = Path.of(args[1]);
        if (Files.exists(output)) throw new IllegalArgumentException("output must be new; never overwrite retained evidence");
        Files.createDirectories(output);
        String phase = System.getProperty("pale_mirror.pekko.phase", "ALL");
        check(Set.of("ALL", "CHECKS", "MEASURE").contains(phase), "unknown experiment phase");
        var input = ExperimentResidentInputs.read(Path.of(args[0]));
        var owners = List.copyOf(input.residents().keySet());
        Files.writeString(output.resolve("inputs.txt"), "tick=" + input.tick() + " fullPopulation="
                + input.state().humanPopulation().residents().size() + " sampledAdmitted=" + input.residents() + "\n");
        var oracle = new HashMap<SubjectId, List<ExperimentResidentInputs.Answer>>();
        owners.forEach(owner -> oracle.put(owner, input.calculate(owner)));
        var rows = new ArrayList<String>();
        rows.add("mode,round,batches,residentCalculations,wallNanos,processCpuNanos,handlerCpuNanos,handlerAllocatedBytes,queueNanos,peakOutstanding,compilationMillis,gcMillis");
        var checks = new ArrayList<String>();
        if (!phase.equals("MEASURE")) {
        for (var mode : ExperimentDispatch.Mode.values()) {
            isolation(mode, owners, input, oracle, checks);
            ShipmentRecoveryExperiment.run(mode, output.resolve("custody-" + mode), checks);
        }
        var canonicalHash = Files.readString(output.resolve("custody-GLOBAL/accepted-state.sha256"));
        for (var mode : ExperimentDispatch.Mode.values())
            check(canonicalHash.equals(Files.readString(output.resolve("custody-" + mode + "/accepted-state.sha256"))),
                    "adapter changed final canonical inventory/payment/state: " + mode);
        checks.add("ALL: byte-identical complete canonical state after actual transport, payment and recovery");
        }
        // New adapter per round: startup/stop and oracle comparison are outside
        // measured processing. Rotate measured order; three complete unreported
        // rounds warm compilation, and each fresh adapter also warms its caches.
        if (!phase.equals("CHECKS")) for (int round = -3; round < 3; round++) {
            var modes = new ArrayList<>(List.of(ExperimentDispatch.Mode.values()));
            Collections.rotate(modes, Math.max(0, round));
            for (var mode : modes) {
                try (var host = new ExperimentDispatch(mode, owners)) {
                    for (int warm = 0; warm < 8; warm++) {
                        var futures = owners.stream().map(owner -> host.submit(owner, () -> input.calculate(owner))).toList();
                        for (var future : futures) future.get(15, TimeUnit.SECONDS);
                    }
                    host.drained();
                    long cpu = OS.getProcessCpuTime(), began = System.nanoTime();
                    long compilation = ManagementFactory.getCompilationMXBean().getTotalCompilationTime(), gc = gcMillis();
                    long businessCpu = host.businessCpu.get(), bytes = host.businessBytes.get(), queued = host.queueNanos.get();
                    var observed = new ArrayList<Map<SubjectId, List<ExperimentResidentInputs.Answer>>>();
                    for (int batch = 0; batch < BATCHES; batch++) {
                        var futures = new LinkedHashMap<SubjectId, CompletableFuture<List<ExperimentResidentInputs.Answer>>>();
                        owners.forEach(owner -> futures.put(owner, host.submit(owner, () -> input.calculate(owner))));
                        var answers = new HashMap<SubjectId, List<ExperimentResidentInputs.Answer>>();
                        for (var entry : futures.entrySet()) answers.put(entry.getKey(), entry.getValue().get(15, TimeUnit.SECONDS));
                        observed.add(Map.copyOf(answers));
                    }
                    host.drained();
                    String row = mode + "," + round + "," + BATCHES + "," + BATCHES * 10
                            + "," + (System.nanoTime() - began) + "," + (OS.getProcessCpuTime() - cpu)
                            + "," + (host.businessCpu.get() - businessCpu) + "," + (host.businessBytes.get() - bytes)
                            + "," + (host.queueNanos.get() - queued) + "," + host.peak.get()
                            + "," + (ManagementFactory.getCompilationMXBean().getTotalCompilationTime() - compilation) + "," + (gcMillis() - gc);
                    for (var answer : observed) check(answer.equals(oracle), "domain answers or full route demands differ: " + mode);
                    if (round >= 0) { rows.add(row); System.out.println(row); }
                }
            }
        }
        Files.write(output.resolve("measurements.csv"), rows);
        Files.write(output.resolve("checks.txt"), checks);
        Files.writeString(output.resolve("scope.txt"), "phase=" + phase + "; Pekko2.0.0; Java21;2 business workers;16 per-owner/32 total admission.\n"
                + "Actual resident planning from one retained checkpoint, five admitted residents per town; full population preserved.\n"
                + "Read-only preparations; route requests remain PLANNING; no canonical decision publication benchmark.\n"
                + "GLOBAL is a serialized-policy control, not the full production engine. JAVA/PEKKO share work and bounds.\n"
                + "CPU includes whole-JVM work; handler allocation excludes framework callbacks outside the envelope.\n"
                + "Shipment is an existing admitted-contract COLD fixture with explicit endpoint preconditions; no native travel claim.\n"
                + "No runtime migration, server change, HOT performance, autonomous trade or exactly-once physical-effect claim.\n");
        System.out.println("PASS phase=" + phase + " correctnessChecks=" + checks.size() + " measuredRows="
                + (rows.size() - 1) + "; source snapshot=" + Path.of(args[0]).toAbsolutePath());
    }
    private static long gcMillis() {
        return ManagementFactory.getGarbageCollectorMXBeans().stream().mapToLong(bean -> Math.max(0, bean.getCollectionTime())).sum();
    }

    private static void isolation(ExperimentDispatch.Mode mode, List<SubjectId> owners,
                                  ExperimentResidentInputs input,
                                  Map<SubjectId, List<ExperimentResidentInputs.Answer>> oracle, List<String> checks) throws Exception {
        var entered = new CountDownLatch(1); var release = new CountDownLatch(1);
        try (var host = new ExperimentDispatch(mode, owners)) {
            var a = host.submit(owners.getFirst(), () -> {
                entered.countDown();
                if (!release.await(15, TimeUnit.SECONDS)) throw new IllegalStateException("controlled gate not released");
                return input.calculate(owners.getFirst());
            });
            try {
                check(entered.await(5, TimeUnit.SECONDS), "first owner did not start");
                var pending = new ArrayList<CompletableFuture<Integer>>();
                for (int index = 1; index < ExperimentDispatch.PER_OWNER; index++)
                    pending.add(host.submit(owners.getFirst(), () -> 1));
                var rejected = host.submit(owners.getFirst(), () -> 2);
                check(rejected.isCompletedExceptionally(), "full owner queue must reject explicitly");
                var b = host.submit(owners.getLast(), () -> input.calculate(owners.getLast()));
                if (mode == ExperimentDispatch.Mode.GLOBAL) {
                    check(!b.isDone(), "serialized control unexpectedly bypassed pending predecessor");
                    checks.add(mode + ": owner B remains behind controlled pending A (expected control limitation)");
                } else {
                    check(b.get(10, TimeUnit.SECONDS).equals(oracle.get(owners.getLast())), "independent owner result differs");
                    check(!a.isDone(), "gate failed to retain A");
                    checks.add(mode + ": owner B completes actual resident calculation while A remains gated and its queue is full");
                }
                release.countDown();
                check(a.get(10, TimeUnit.SECONDS).equals(oracle.get(owners.getFirst())), "gated answer differs");
                b.get(10, TimeUnit.SECONDS);
                for (var future : pending) check(future.get(5, TimeUnit.SECONDS) == 1, "accepted work lost");
                var failure = host.submit(owners.getLast(), () -> { throw new IllegalArgumentException("injected calculation failure"); });
                try { failure.get(5, TimeUnit.SECONDS); throw new AssertionError("failure disappeared"); }
                catch (ExecutionException expected) { check(expected.getCause() instanceof IllegalArgumentException, "wrong failure"); }
                check(host.submit(owners.getLast(), () -> 7).get(5, TimeUnit.SECONDS) == 7, "owner did not resume after failed calculation");
                checks.add(mode + ": bounded admission, accepted work drain and explicit failure/continuation PASS");
            } finally { release.countDown(); }
        }
    }
    static void check(boolean condition, String detail) { if (!condition) throw new AssertionError(detail); }
}
