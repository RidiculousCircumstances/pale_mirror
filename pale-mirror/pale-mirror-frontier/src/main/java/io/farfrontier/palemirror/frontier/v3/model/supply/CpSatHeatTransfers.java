package io.farfrontier.palemirror.frontier.v3.model.supply;

import com.google.ortools.sat.*;
import java.util.*;
import java.util.function.BiFunction;

/** Station-scoped heat conservation and dated transfer constraints in the caller's CP model. */
final class CpSatHeatTransfers {
    private record HeatSource(String scope, String event, LinearArgument quantity, long maximum, LinearArgument date, IntVar rank) { }
    private record HeatNeed(String event, IntVar start, IntVar rank, String scope, IntVar input) { }
    private record HeatFlow(HeatSource source, HeatNeed need, IntVar quantity) { }
    private final CpModel model;
    private final List<SupplyPlanner.Process> processes;
    private final Map<String, ProductionChainAllocation.ProcessStock> local;
    private final boolean relaxed;
    private final BiFunction<Long, String, IntVar> integers;
    private final Map<String, Long> initialHeat = new HashMap<>();
    private final List<HeatSource> heatSources = new ArrayList<>();
    private final List<HeatNeed> heatNeeds = new ArrayList<>();
    private final List<HeatFlow> heatFlows = new ArrayList<>();
    CpSatHeatTransfers(CpModel model, List<SupplyPlanner.Process> processes,
            Map<String, ProductionChainAllocation.ProcessStock> local, boolean relaxed, BiFunction<Long, String, IntVar> integers) {
        this.model = model; this.processes = processes; this.local = local; this.relaxed = relaxed; this.integers = integers;
    }
    void initial(String scope, long amount) { initialHeat.put(scope, amount); }
    private IntVar integer(long maximum, String name) { return integers.apply(maximum, name); }
    private static LinearExpr sum(Collection<? extends LinearArgument> values) {
        var builder = LinearExpr.newBuilder(); values.forEach(builder::add); return builder.build();
    }
    private static LinearExpr difference(LinearArgument a, LinearArgument b) { return LinearExpr.newBuilder().add(a).addTerm(b, -1).build(); }
    private long bound(String scope) {
        long required = 0, largest = 0;
        for (var process : processes) {
            var local = this.local.get(process.id());
            if (!Objects.equals(scope, local == null ? process.id() : local.scope())) continue;
            required = Math.addExact(required, Math.multiplyExact(process.maximumBatches(), process.burnTicksPerBatch()));
            largest = Math.max(largest, process.fuels().values().stream().mapToLong(Long::longValue).max().orElse(0));
        }
        return Math.addExact(Math.addExact(required, initialHeat.getOrDefault(scope, 0L)), largest);
    }
    Map<String, IntVar> add(SupplyPlanner.Process p, String scope, long initial, String event,
            long maximum, IntVar added, BoolVar active, IntVar start, IntVar end, IntVar rank) {
        initialHeat.putIfAbsent(scope, initial);
        long required = Math.multiplyExact(maximum, p.burnTicksPerBatch());
        long heatMaximum = bound(scope);
        var incoming = integer(heatMaximum, "heat-in"); var remainder = integer(heatMaximum, "heat-remainder");
        var energy = LinearExpr.newBuilder().add(incoming);
        var fuels = new TreeMap<String, IntVar>();
        p.fuels().forEach((item, burn) -> {
            long units = Math.ceilDiv(required, burn);
            var fuel = integer(units, "fuel"); fuels.put(item, fuel); energy.addTerm(fuel, burn);
            model.addLessOrEqual(fuel, LinearExpr.term(active, units));
        });
        model.addLessOrEqual(incoming, LinearExpr.term(active, heatMaximum));
        model.addLessOrEqual(remainder, LinearExpr.term(active, heatMaximum));
        var used = integer(Math.multiplyExact(maximum, p.burnTicksPerBatch()), "heat-used");
        model.addEquality(used, LinearExpr.term(added, p.burnTicksPerBatch()));
        model.addEquality(sum(List.of(used, remainder)), energy);
        heatNeeds.add(new HeatNeed(event, start, rank, scope, incoming));
        heatSources.add(new HeatSource(scope, event, remainder, heatMaximum, end, rank));
        return fuels;
    }
    /** Heat follows one physical station timeline. A remainder expires during a
     * gap; it is not perpetual stock and cannot fork into several successors. */
    void connect() {
        initialHeat.forEach((scope, amount) -> { if (amount > 0) heatSources.add(new HeatSource(scope, null, model.newConstant(amount), amount, model.newConstant(0), null)); });
        var outgoing = new IdentityHashMap<HeatSource, List<IntVar>>();
        var successors = new IdentityHashMap<HeatSource, List<Literal>>();
        for (var need : heatNeeds) {
            var incoming = new ArrayList<IntVar>(); var predecessors = new ArrayList<Literal>();
            for (var source : heatSources) {
                if (!source.scope().equals(need.scope()) || Objects.equals(source.event(), need.event())) continue;
                var amount = integer(source.maximum(), "heat-flow"); var active = model.newBoolVar("heat-flow-active");
                model.addGreaterOrEqual(amount, 1).onlyEnforceIf(active); model.addEquality(amount, 0).onlyEnforceIf(active.not());
                model.addLessOrEqual(amount, source.quantity());
                if (!relaxed) {
                    model.addLessOrEqual(source.date(), need.start()).onlyEnforceIf(active);
                    model.addLessOrEqual(sum(List.of(amount, difference(need.start(), source.date()))), source.quantity()).onlyEnforceIf(active);
                    if (source.event() != null) model.addLessThan(source.rank(), need.rank()).onlyEnforceIf(active);
                }
                incoming.add(amount); predecessors.add(active);
                heatFlows.add(new HeatFlow(source, need, amount));
                outgoing.computeIfAbsent(source, ignored -> new ArrayList<>()).add(amount);
                successors.computeIfAbsent(source, ignored -> new ArrayList<>()).add(active);
            }
            model.addEquality(sum(incoming), need.input());
            if (!relaxed && !predecessors.isEmpty()) model.addAtMostOne(predecessors.toArray(Literal[]::new));
        }
        outgoing.forEach((source, amounts) -> model.addLessOrEqual(sum(amounts), source.quantity()));
        if (!relaxed) successors.values().forEach(values -> model.addAtMostOne(values.toArray(Literal[]::new)));
    }
    List<ProductionMaterialWitness.HeatTransfer> selected(CpSolver solver) {
        var heat = new ArrayList<ProductionMaterialWitness.HeatTransfer>();
        for (var flow : heatFlows) {
            long quantity = solver.value(flow.quantity()); if (quantity == 0) continue;
            heat.add(new ProductionMaterialWitness.HeatTransfer(Optional.ofNullable(flow.source().event()), flow.need().event(), flow.need().scope(),
                    solver.value(flow.source().quantity()), quantity, solver.value(flow.source().date()), solver.value(flow.need().start())));
        }
        return heat;
    }
}
