package io.farfrontier.palemirror.frontier.v3.model.supply;

import com.google.ortools.Loader;
import com.google.ortools.sat.*;
import java.util.*;

/** Pure finite material-flow optimization. No world reads, resource claims or executors.
 * A positive flow carries a causal date; cycles cannot manufacture their own inputs. */
final class CpSatProductionPlanning {
    private static final int MAX_BATCH_EVENTS = 512, MAX_MATERIAL_FLOWS = 32768;
    record Outcome(long quantity, long existingStock, long requestReady, Map<String, Long> produced,
            List<ProductionChainAllocation.PlannedProcess> planned, boolean coverageOptimal, Map<String, List<ProductionChainAllocation.Carry>> carry, Map<String, Integer> events,long monetaryCost, List<ProductionChainAllocation.Release> releases, Optional<ProductionChainAllocation.Footprint> footprint,
            Optional<ProductionChainAllocation.Expenditure> expenditure, Optional<ProductionMaterialWitness> materialWitness) {
        static final Outcome EMPTY = new Outcome(0, 0, 0, Map.of(), List.of(), true, Map.of(), Map.of(),0, List.of(), Optional.empty(), Optional.empty(), Optional.empty());
        Outcome { produced = Map.copyOf(produced); planned = List.copyOf(planned); carry = Map.copyOf(carry); events = Map.copyOf(events); releases = List.copyOf(releases); }
    }
    private static final class Native { static { Loader.loadNativeLibraries(); } static void load() { } }
    private record Source(String item, LinearArgument quantity, long maximum, LinearArgument date,
            String process, String localScope, boolean fuelOnly, boolean existing, boolean purchased) { }
    private record Need(String item, LinearArgument quantity, long maximum, LinearArgument date,
            String process, String scope, boolean fuel, Set<String> allowed, boolean fresh, boolean root, List<ProductionChainAllocation.Carry> carry) {
        Need(String item, LinearArgument quantity, long maximum, LinearArgument date, String process, String scope, boolean fuel, Set<String> allowed, boolean fresh, boolean root) { this(item, quantity, maximum, date, process, scope, fuel, allowed, fresh, root, List.of()); }
    }
    private record Flow(Source source, Need need, IntVar quantity) { }
    private record Work(String id, SupplyPlanner.Process process, IntVar count, IntVar added, IntVar start, IntVar end,
            IntVar labour, IntVar service, BoolVar active, Map<String, IntVar> fuels) { }
    private record HeatSource(String scope, String event, LinearArgument quantity, long maximum, LinearArgument date) { }
    private record HeatNeed(Work work, String scope, IntVar input, IntVar remainder) { }
    private record HeatFlow(HeatSource source, HeatNeed need, IntVar quantity) { }
    private final CpModel model;
    private final ProductionChainAllocation.Basis basis;
    private final List<SupplyPlanner.Process> processes;
    private final List<Source> sources = new ArrayList<>();
    private final List<Need> needs = new ArrayList<>();
    private final List<Flow> flows = new ArrayList<>();
    private final Map<Need, Long> heldByAcceptedRoot = new IdentityHashMap<>();
    private final List<Work> works = new ArrayList<>();
    private final Map<String, List<IntVar>> workerAllocations = new HashMap<>();
    private final LinearExprBuilder costs = LinearExpr.newBuilder();
    private final LinearExprBuilder inputExpense = LinearExpr.newBuilder(), labourExpense = LinearExpr.newBuilder(), operatingExpense = LinearExpr.newBuilder(), productiveTicks = LinearExpr.newBuilder();
    private final List<HeatSource> heatSources = new ArrayList<>();
    private final List<HeatNeed> heatNeeds = new ArrayList<>();
    private final List<HeatFlow> heatFlows = new ArrayList<>();
    private final Map<String, String> eventProcesses = new HashMap<>();
    private final boolean relaxed;
    private final CpSatLabourEnvelope labourEnvelope;
    private boolean completeExpansion = true;
    private final Map<String, Long> initialHeat = new HashMap<>();
    private final Map<String, IntVar> counts = new HashMap<>();
    private final Map<String, IntVar> ranks = new HashMap<>();
    private final Map<String, List<IntervalVar>> intervals = new HashMap<>();
    private final Map<String, Long> reservations;
    private final long horizon;
    private record CurveKey(int count, List<FiniteProductionCapacity.Limit> limits) { }
    private final Map<CurveKey, IntVar> curves = new HashMap<>();
    private int serial;
    private CpSatProductionPlanning(ProductionChainAllocation.Basis basis, List<ProductionChainAllocation.Goal> goals,
            ProductionChainAllocation.Goal request, Map<String, List<SupplyPlanner.Arrival>> arrivals, Map<String, Long> reservations, int slots, boolean relaxed) {
        this(new CpModel(), basis, goals, request, arrivals, reservations, slots, relaxed);
    }
    private CpSatProductionPlanning(CpModel model, ProductionChainAllocation.Basis basis, List<ProductionChainAllocation.Goal> goals,
            ProductionChainAllocation.Goal request, Map<String, List<SupplyPlanner.Arrival>> arrivals, Map<String, Long> reservations, int slots, boolean relaxed) {
        this(model, basis, goals, request, arrivals, reservations, slots, relaxed, 0);
    }
    private CpSatProductionPlanning(CpModel model, ProductionChainAllocation.Basis basis, List<ProductionChainAllocation.Goal> goals,
            ProductionChainAllocation.Goal request, Map<String, List<SupplyPlanner.Arrival>> arrivals, Map<String, Long> reservations, int slots, boolean relaxed,
            long optionalLatestDate) {
        this.model = model;
        this.basis = basis; this.reservations = reservations; this.relaxed = relaxed;
        labourEnvelope = new CpSatLabourEnvelope(model, basis.labourCalendar(), basis.labour(), basis.absences());
        var roots = new ArrayList<>(goals); if (request != null) roots.add(request);
        var required = new HashSet<String>();
        roots.forEach(root -> root.carry().forEach(carry -> required.add(carry.process())));
        for (var goal : roots) for (var p : basis.processes())
            if (p.product().equals(goal.item()) && goal.allowed().contains(p.id())) required.add(p.id());
        boolean changed;
        do {
            var inputs = new HashSet<String>();
            var predecessors = new HashSet<String>();
            for (var p : basis.processes()) if (required.contains(p.id())) {
                inputs.addAll(p.inputs().keySet()); inputs.addAll(p.fuels().keySet());
                var stock = basis.local().get(p.id()); if (stock != null) predecessors.addAll(stock.predecessors());
            }
            changed = required.addAll(predecessors);
            for (var p : basis.processes()) if (inputs.contains(p.product())) changed |= required.add(p.id());
        } while (changed);
        processes = basis.processes().stream().filter(p -> required.contains(p.id())).sorted(Comparator.comparing(SupplyPlanner.Process::id)).toList();
        long finite;
        if (roots.stream().allMatch(goal -> goal.deadline() != Long.MAX_VALUE)) {
            finite = roots.stream().mapToLong(ProductionChainAllocation.Goal::deadline).max().orElse(0);
        } else {
            long maximumDate = java.util.stream.Stream.concat(arrivals.values().stream(), basis.purchases().values().stream())
                    .flatMap(List::stream).mapToLong(SupplyPlanner.Arrival::afterTicks).max().orElse(0);
            maximumDate = Math.max(maximumDate, optionalLatestDate);
            long totalDuration = processes.stream().mapToLong(p -> p.completionTicks(p.maximumBatches())).reduce(0, Math::addExact);
            long totalLabour = processes.stream().mapToLong(p -> p.labourTicks(p.maximumBatches()) - p.labourTicks(basis.used().getOrDefault(p.id(), 0L)))
                    .reduce(0, Math::addExact);
            // No deadline means a conservative finite search bound, not a new
            // deadline at the end of continuous service. All absences can end
            // first and all finite work can then run serially across WORK windows.
            maximumDate = Math.max(maximumDate, basis.absences().values().stream().flatMap(List::stream)
                    .mapToLong(ProductionChainAllocation.Absence::until).max().orElse(0));
            long serviceBound = Math.max(totalDuration, totalLabour);
            if (basis.labourCalendar().isPresent()) {
                var clock = basis.labourCalendar().orElseThrow();
                finite = Math.subtractExact(clock.schedule().workCompletionTick(Math.addExact(clock.phase(), maximumDate), serviceBound), clock.phase());
            } else finite = Math.addExact(maximumDate, serviceBound);
            for (var goal : roots) if (goal.deadline() != Long.MAX_VALUE) finite = Math.max(finite, goal.deadline());
        }
        horizon = Math.max(1, Math.min(finite, Long.MAX_VALUE / 1024));
        basis.stock().forEach((item, amount) -> {
            if (amount > 0) sources.add(new Source(item, model.newConstant(amount), amount, model.newConstant(0), null, null, false, true, false));
        });
        arrivals.forEach((item, lots) -> lots.forEach(lot -> {
            if (lot.afterTicks() <= horizon) sources.add(new Source(item, model.newConstant(lot.quantity()), lot.quantity(),
                    model.newConstant(lot.afterTicks()), null, null, false, false, false));
        }));
        basis.purchases().forEach((item, lots) -> lots.forEach(lot -> {
            if (lot.afterTicks() <= horizon) sources.add(new Source(item, model.newConstant(lot.quantity()), lot.quantity(),
                    model.newConstant(lot.afterTicks()), null, null, false, false, true));
        }));
        var scopes = new TreeMap<String, ProductionChainAllocation.ProcessStock>();
        basis.local().values().forEach(value -> scopes.putIfAbsent(value.scope(), value));
        scopes.forEach((scope, value) -> {
            value.inputs().forEach((item, amount) -> addLocalSource(scope, item, amount, false));
            value.fuels().forEach((item, amount) -> addLocalSource(scope, item, amount, true));
            initialHeat.put(scope, value.heat());
        });
        var slotCounts = new HashMap<String, Integer>(); long events = 0;
        for (var p : processes) {
            int retained = roots.stream().flatMap(root -> root.carry().stream()).filter(carry -> carry.process().equals(p.id()))
                    .mapToInt(carry -> Integer.parseInt(carry.event().substring(carry.event().lastIndexOf('#') + 1)) + 1).max().orElse(1);
            int planned = roots.stream().mapToInt(root -> root.events().getOrDefault(p.id(), 1)).max().orElse(1);
            int limit = Math.max(Math.max(slots, retained), planned); slotCounts.put(p.id(), limit);
            events += Math.min(limit, Math.max(0, p.recipesAvailableBy(horizon) - basis.used().getOrDefault(p.id(), 0L)));
        }
        if (events > MAX_BATCH_EVENTS) throw new ProductionPlanningIncomplete("production event model exceeds retained capacity");
        for (var p : processes) addWork(p, slotCounts.get(p.id()));
        constrainLabour(); constrainFinite(); constrainPredecessors(); if (!relaxed) constrainMachines();
        connectHeat();
    }
    private void addLocalSource(String scope, String item, long amount, boolean fuel) {
        if (amount > 0) sources.add(new Source(item, model.newConstant(amount), amount, model.newConstant(0), null, scope, fuel, false, false));
    }
    private IntVar integer(long max, String name) { return model.newIntVar(0, max, name + ":" + serial++); }
    private static LinearExpr sum(Collection<? extends LinearArgument> values) {
        var builder = LinearExpr.newBuilder(); values.forEach(builder::add); return builder.build();
    }
    private static LinearExpr difference(LinearArgument a, LinearArgument b) { return LinearExpr.newBuilder().add(a).addTerm(b, -1).build(); }
    private IntVar scaled(IntVar value, long coefficient, long maximum, String name) {
        var scaled = integer(Math.multiplyExact(maximum, coefficient), name);
        model.addEquality(scaled, LinearExpr.term(value, coefficient)); return scaled;
    }
    /** Exact cumulative curve. Equal plateaus and affine runs share constraints;
     * do not expand a linear tool-wear curve into hundreds of Boolean choices. */
    private IntVar step(IntVar count, List<FiniteProductionCapacity.Limit> limits, String name) {
        return curves.computeIfAbsent(new CurveKey(count.getIndex(), limits),
                ignored -> cumulative(model, count, limits, name + ":" + serial++));
    }
    private record CurveRange(long first, long last, long value) { }
    private static IntVar cumulative(CpModel model, IntVar count, List<FiniteProductionCapacity.Limit> limits, String name) {
        long maximum = count.getDomain().max();
        var ranges = new ArrayList<CurveRange>(); ranges.add(new CurveRange(0, 0, 0));
        long previous = 0;
        for (int i = 0; i < limits.size() && previous < maximum;) {
            int end = i;
            while (end + 1 < limits.size() && limits.get(end + 1).units() == limits.get(i).units()) end++;
            long last = Math.min(maximum, limits.get(end).recipes());
            ranges.add(new CurveRange(previous + 1, last, limits.get(i).units()));
            previous = last; i = end + 1;
        }
        var value = model.newIntVar(0, ranges.getLast().value(), name);
        var choices = new ArrayList<Literal>();
        for (int i = 0; i < ranges.size();) {
            var first = ranges.get(i); int end = i; long slope = 0;
            if (first.first() == first.last() && i + 1 < ranges.size()
                    && ranges.get(i + 1).first() == ranges.get(i + 1).last()) {
                slope = ranges.get(i + 1).value() - first.value(); end++;
                while (end + 1 < ranges.size() && ranges.get(end + 1).first() == ranges.get(end + 1).last()
                        && ranges.get(end + 1).value() - ranges.get(end).value() == slope) end++;
            }
            long offset;
            try { offset = Math.subtractExact(first.value(), Math.multiplyExact(slope, first.first())); }
            catch (ArithmeticException overflow) { end = i; slope = 0; offset = first.value(); }
            var expression = LinearExpr.affine(count, slope, offset);
            if (i == 0 && end == ranges.size() - 1) model.addEquality(value, expression);
            else {
                var choice = model.newBoolVar(name + ":range:" + i); choices.add(choice);
                model.addGreaterOrEqual(count, first.first()).onlyEnforceIf(choice);
                model.addLessOrEqual(count, ranges.get(end).last()).onlyEnforceIf(choice);
                model.addEquality(value, expression).onlyEnforceIf(choice);
            }
            i = end + 1;
        }
        if (!choices.isEmpty()) model.addExactlyOne(choices.toArray(Literal[]::new));
        return value;
    }
    private IntVar operationCount(IntVar count, SupplyPlanner.Process p) {
        var operations = integer(Math.ceilDiv(p.maximumBatches(), p.recipesPerOperation()), "operations");
        model.addDivisionEquality(operations, LinearExpr.affine(count, 1, p.recipesPerOperation() - 1), model.newConstant(p.recipesPerOperation())); return operations;
    }
    private static long duration(SupplyPlanner.Process p, long count) {
        return count == 0 ? 0 : Math.addExact(p.firstOutputDelayTicks(), Math.multiplyExact(Math.ceilDiv(count, p.recipesPerOperation()) - 1, p.operationTicks()));
    }
    private IntVar calendar(IntVar recipes, SupplyPlanner.Process process) {
        var result = integer(duration(process, recipes.getDomain().max()), "calendar-prefix");
        var nonempty = model.newBoolVar("calendar-nonempty");
        model.addGreaterOrEqual(recipes, 1).onlyEnforceIf(nonempty); model.addEquality(recipes, 0).onlyEnforceIf(nonempty.not());
        model.addEquality(result, LinearExpr.affine(operationCount(recipes, process), process.operationTicks(),
                process.firstOutputDelayTicks() - process.operationTicks())).onlyEnforceIf(nonempty);
        model.addEquality(result, 0).onlyEnforceIf(nonempty.not());
        return result;
    }
    private long heatBound(String scope) {
        long required = 0, largest = 0;
        for (var process : processes) {
            var local = basis.local().get(process.id());
            if (!Objects.equals(scope, local == null ? process.id() : local.scope())) continue;
            required = Math.addExact(required, Math.multiplyExact(process.maximumBatches(), process.burnTicksPerBatch()));
            largest = Math.max(largest, process.fuels().values().stream().mapToLong(Long::longValue).max().orElse(0));
        }
        return Math.addExact(Math.addExact(required, initialHeat.getOrDefault(scope, 0L)), largest);
    }
    private void addWork(SupplyPlanner.Process p, int slots) {
        long prior = basis.used().getOrDefault(p.id(), 0L);
        if (prior > p.maximumBatches()) throw new IllegalArgumentException("used production exceeds capacity");
        long maximum = Math.max(prior, p.recipesAvailableBy(horizon));
        int count = (int) Math.min(slots, maximum - prior);
        completeExpansion &= count == maximum - prior;
        var stock = basis.local().get(p.id()); String scope = stock == null ? null : stock.scope();
        IntVar before = model.newIntVar(prior, prior, "prior:" + p.id());
        LinearArgument previousEnd = model.newConstant(Math.min(horizon, duration(p, prior)));
        IntVar beforeCalendar = model.newIntVar(duration(p, prior), duration(p, prior), "prior-calendar");
        BoolVar previousActive = null;
        for (int index = 0; index < count; index++) {
            String id = p.id() + "#" + index; eventProcesses.put(id, p.id());
            var added = integer(maximum - prior, "batch:" + id);
            var total = model.newIntVar(prior, maximum, "prefix:" + id);
            model.addEquality(total, sum(List.of(before, added)));
            var on = model.newBoolVar("active:" + id);
            model.addGreaterOrEqual(added, 1).onlyEnforceIf(on); model.addEquality(added, 0).onlyEnforceIf(on.not());
            if (previousActive != null) model.addImplication(on, previousActive);
            var start = integer(horizon, "start:" + id); var end = integer(horizon, "end:" + id);
            ranks.put(id, integer(MAX_BATCH_EVENTS, "dependency-rank"));
            model.addEquality(start, 0).onlyEnforceIf(on.not()); model.addEquality(end, 0).onlyEnforceIf(on.not());
            var operations = operationCount(added, p);
            var ownCalendar = calendar(added, p); var totalCalendar = calendar(total, p);
            var service = integer(Math.max(duration(p, maximum - prior), duration(p, maximum) - duration(p, prior)), "service");
            model.addMaxEquality(service, new LinearArgument[]{ownCalendar, difference(totalCalendar, beforeCalendar)});
            boolean declaredRelease = !p.releases().isEmpty() && p.inputs().isEmpty() && p.burnTicksPerBatch() == 0;
            boolean humanService = !p.labourCapacity().isEmpty() && p.labourTicks(maximum) > p.labourTicks(prior);
            IntVar elapsed = service;
            if (!relaxed && !declaredRelease && humanService) {
                elapsed = integer(horizon, "elapsed-service");
                model.addEquality(elapsed, difference(end, start));
            }
            if (!relaxed) {
                if (declaredRelease) {
                    model.addEquality(start, 0);
                    var curve = p.releases().stream().map(r -> new FiniteProductionCapacity.Limit(r.recipes(), r.afterTicks())).toList();
                    model.addGreaterOrEqual(end, step(total, curve, "release")).onlyEnforceIf(on);
                } else {
                    model.addGreaterOrEqual(start, previousEnd).onlyEnforceIf(on);
                    if (humanService) model.addGreaterOrEqual(end, sum(List.of(start, service))).onlyEnforceIf(on);
                    else model.addEquality(end, sum(List.of(start, service))).onlyEnforceIf(on);
                    model.addGreaterOrEqual(end, totalCalendar).onlyEnforceIf(on);
                }
            }
            IntVar labour;
            if (p.labourLimits().isEmpty()) labour = scaled(operations, p.labourTicksPerOperation(), Math.ceilDiv(maximum - prior, p.recipesPerOperation()), "labour-new");
            else {
                labour = integer(p.labourTicks(maximum) - p.labourTicks(prior), "labour-new");
                model.addEquality(labour, difference(step(total, p.labourLimits(), "labour-prefix"), step(before, p.labourLimits(), "labour-before")));
            }
            if(basis.costing().isPresent()) {
                var valuation=basis.costing().orElseThrow();
                costs.addTerm(labour,valuation.labourValuePerTick());
                costs.addTerm(operations,valuation.expenses().getOrDefault(p.id(),0L));
                labourExpense.addTerm(labour, valuation.labourValuePerTick()); productiveTicks.add(labour);
                operatingExpense.addTerm(operations, valuation.expenses().getOrDefault(p.id(), 0L));
            } else { costs.add(labour); costs.add(added); costs.add(end); }
            if (scope != null && !relaxed) intervals.computeIfAbsent(scope, ignored -> new ArrayList<>()).add(
                    model.newOptionalIntervalVar(start, elapsed, end, on, "machine:" + id));
            var output = scaled(added, p.outputPerBatch(), maximum - prior, "output");
            sources.add(new Source(p.product(), output, Math.multiplyExact(maximum - prior, p.outputPerBatch()), end, id, null, false, false, false));
            p.inputs().forEach((item, quantity) -> needs.add(new Need(item, scaled(added, quantity, maximum - prior, "input"),
                    Math.multiplyExact(maximum - prior, quantity), start, id, scope, false, null, false, false)));
            var fuels = new TreeMap<String, IntVar>();
            var work = new Work(id, p, total, added, start, end, labour, service, on, fuels);
            if (p.burnTicksPerBatch() > 0) {
                String heatScope = scope == null ? p.id() : scope;
                initialHeat.putIfAbsent(heatScope, scope == null ? basis.heat().getOrDefault(p.id(), 0L) : stock.heat());
                long required = Math.multiplyExact(maximum - prior, p.burnTicksPerBatch());
                long heatMaximum = heatBound(heatScope);
                var incoming = integer(heatMaximum, "heat-in"); var remainder = integer(heatMaximum, "heat-remainder");
                var energy = LinearExpr.newBuilder().add(incoming);
                p.fuels().forEach((item, burn) -> {
                    long units = Math.ceilDiv(required, burn);
                    var fuel = integer(units, "fuel"); fuels.put(item, fuel); energy.addTerm(fuel, burn);
                    model.addLessOrEqual(fuel, LinearExpr.term(on, units));
                    needs.add(new Need(item, fuel, units, start, id, scope, true, null, false, false));
                });
                model.addLessOrEqual(incoming, LinearExpr.term(on, heatMaximum));
                model.addLessOrEqual(remainder, LinearExpr.term(on, heatMaximum));
                model.addEquality(sum(List.of(scaled(added, p.burnTicksPerBatch(), maximum - prior, "heat-used"), remainder)), energy);
                heatNeeds.add(new HeatNeed(work, heatScope, incoming, remainder));
                heatSources.add(new HeatSource(heatScope, id, remainder, heatMaximum, end));
            }
            works.add(work); before = total; beforeCalendar = totalCalendar; previousEnd = end; previousActive = on;
        }
        counts.put(p.id(), before);
    }
    /** Heat follows one physical station timeline. A remainder expires during a
     * gap; it is not perpetual stock and cannot fork into several successors. */
    private void connectHeat() {
        initialHeat.forEach((scope, amount) -> { if (amount > 0) heatSources.add(new HeatSource(scope, null, model.newConstant(amount), amount, model.newConstant(0))); });
        var outgoing = new IdentityHashMap<HeatSource, List<IntVar>>();
        var successors = new IdentityHashMap<HeatSource, List<Literal>>();
        for (var need : heatNeeds) {
            var incoming = new ArrayList<IntVar>(); var predecessors = new ArrayList<Literal>();
            for (var source : heatSources) {
                if (!source.scope().equals(need.scope()) || Objects.equals(source.event(), need.work().id())) continue;
                var amount = integer(source.maximum(), "heat-flow"); var active = model.newBoolVar("heat-flow-active");
                model.addGreaterOrEqual(amount, 1).onlyEnforceIf(active); model.addEquality(amount, 0).onlyEnforceIf(active.not());
                model.addLessOrEqual(amount, source.quantity());
                if (!relaxed) {
                    model.addLessOrEqual(source.date(), need.work().start()).onlyEnforceIf(active);
                    model.addLessOrEqual(sum(List.of(amount, difference(need.work().start(), source.date()))), source.quantity()).onlyEnforceIf(active);
                    if (source.event() != null) model.addLessThan(ranks.get(source.event()), ranks.get(need.work().id())).onlyEnforceIf(active);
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
    private void constrainLabour() {
        for (var p : basis.processes()) {
            var jobs = works.stream().filter(w -> w.process().id().equals(p.id())).toList();
            long reserved = p.labourTicks(reservations.getOrDefault(p.id(), 0L));
            if (p.labourCapacity().isEmpty() || jobs.isEmpty() && reserved == 0) continue;
            var processAllocations = new HashMap<String, List<IntVar>>();
            for (var job : jobs) {
                var crew = new ArrayList<IntVar>();
                p.labourCapacity().forEach((worker, declared) -> {
                    long capacity = Math.min(declared, basis.labour().getOrDefault(worker, 0L));
                    if (capacity > 0) {
                        var use = integer(capacity, "worker"); crew.add(use);
                        workerAllocations.computeIfAbsent(worker, ignored -> new ArrayList<>()).add(use);
                        processAllocations.computeIfAbsent(worker, ignored -> new ArrayList<>()).add(use);
                        if (!relaxed) labourEnvelope.add(worker, job.start(), job.end(), use);
                    }
                });
                model.addEquality(sum(crew), job.labour());
            }
            if (reserved > 0) {
                // Undated reservations occupy the finite total budget. They
                // cannot be assigned a fabricated early completion deadline.
                var crew = new ArrayList<IntVar>();
                p.labourCapacity().forEach((worker, declared) -> {
                    var use = integer(Math.min(declared, basis.labour().getOrDefault(worker, 0L)), "reserved-worker");
                    crew.add(use); workerAllocations.computeIfAbsent(worker, ignored -> new ArrayList<>()).add(use);
                    processAllocations.computeIfAbsent(worker, ignored -> new ArrayList<>()).add(use);
                });
                model.addEquality(sum(crew), reserved);
            }
            processAllocations.forEach((worker, values) -> model.addLessOrEqual(sum(values), p.labourCapacity().get(worker)));
        }
        workerAllocations.forEach((worker, values) -> model.addLessOrEqual(sum(values), basis.labour().getOrDefault(worker, 0L)));
        if (!relaxed) labourEnvelope.seed(horizon);
    }
    private boolean refineLabour(CpSolver solver, CpSolverStatus status) {
        return !relaxed && (status == CpSolverStatus.OPTIMAL || status == CpSolverStatus.FEASIBLE) && labourEnvelope.refine(solver);
    }
    private void constrainFinite() {
        var capacity = new TreeMap<String, Long>(); var allocations = new HashMap<String, List<IntVar>>();
        for (var p : basis.processes()) if (p.finite().isPresent()) {
            var finite = p.finite().orElseThrow();
            finite.available().forEach((pool, amount) -> {
                var before = capacity.putIfAbsent(pool, amount);
                if (before != null && !before.equals(amount)) throw new IllegalArgumentException("inconsistent finite capacity");
            });
            var used = counts.get(p.id());
            for (var requirement : finite.requirements()) {
                var required = used == null ? model.newConstant(requirement.required(basis.used().getOrDefault(p.id(), 0L)))
                        : step(used, requirement.cumulative(), "finite-required");
                var assignment = new ArrayList<IntVar>();
                requirement.available().forEach((pool, amount) -> {
                    var use = integer(amount, "finite-use"); assignment.add(use); allocations.computeIfAbsent(pool, ignored -> new ArrayList<>()).add(use);
                });
                model.addEquality(sum(assignment), required);
            }
        }
        allocations.forEach((pool, values) -> model.addLessOrEqual(sum(values), capacity.get(pool)));
    }
    /** A real operation may still occupy a shared station while waiting for
     * input. Its successor cannot use the calendar merely because the sum fits. */
    private void constrainPredecessors() {
        for (var work : works) {
            var stock = basis.local().get(work.process().id());
            if (stock == null) continue;
            for (var predecessor : stock.predecessors()) {
                if (predecessor.equals(work.process().id())) continue;
                var prior = processes.stream().filter(process -> process.id().equals(predecessor)).findFirst().orElseThrow();
                model.addEquality(counts.get(predecessor), prior.maximumBatches()).onlyEnforceIf(work.active());
                if (!relaxed) for (var previous : works) if (previous.process().id().equals(predecessor))
                    model.addGreaterOrEqual(work.start(), previous.end()).onlyEnforceIf(work.active());
            }
        }
    }
    private void constrainMachines() {
        var totals = new HashMap<String, LinearExprBuilder>(); var calendars = new HashMap<String, Long>();
        for (var p : basis.processes()) {
            var stock = basis.local().get(p.id()); if (stock == null) continue;
            calendars.put(stock.scope(), stock.operatingTicks());
            var total = totals.computeIfAbsent(stock.scope(), ignored -> LinearExpr.newBuilder());
            total.add(duration(p, basis.used().getOrDefault(p.id(), 0L)));
            works.stream().filter(w -> w.process().id().equals(p.id())).forEach(w -> total.add(w.service()));
        }
        totals.forEach((scope, total) -> model.addLessOrEqual(total, calendars.get(scope)));
        intervals.values().forEach(values -> model.addNoOverlap(values.toArray(IntervalVar[]::new)));
    }
    private void connect() {
        basis.serviceCaps().forEach((product, maximum) -> {
            var total = LinearExpr.newBuilder();
            basis.processes().stream().filter(process -> process.product().equals(product))
                    .forEach(process -> { var count = counts.get(process.id()); if (count != null) total.add(count); });
            model.addLessOrEqual(total, maximum);
        });
        var incoming = new IdentityHashMap<Need, List<IntVar>>(); var outgoing = new IdentityHashMap<Source, List<IntVar>>();
        long maximumPrice = Math.max(1, basis.prices().values().stream().filter(v -> v != Long.MAX_VALUE).mapToLong(Long::longValue).max().orElse(1));
        for (var need : needs) {
            for (var source : sources) {
                if (!source.item().equals(need.item()) || source.maximum() == 0 || !relaxed && source.process() != null && source.process().equals(need.process())) continue;
                if (source.localScope() != null && (!source.localScope().equals(need.scope()) || source.fuelOnly() != need.fuel())) continue;
                if (need.fresh() && source.process() == null) continue;
                var carry = need.carry().stream().filter(value -> value.event().equals(source.process())).findFirst();
                if (need.allowed() != null && source.process() != null && !need.allowed().contains(eventProcesses.get(source.process())) && carry.isEmpty()) continue;
                var amount = integer(Math.min(need.maximum(), source.maximum()), "flow");
                var on = model.newBoolVar("flow-active:" + serial++);
                model.addGreaterOrEqual(amount, 1).onlyEnforceIf(on); model.addEquality(amount, 0).onlyEnforceIf(on.not());
                if (!relaxed) model.addLessOrEqual(source.date(), need.date()).onlyEnforceIf(on);
                if (carry.isPresent() && need.allowed() != null && !need.allowed().contains(eventProcesses.get(source.process()))) {
                    model.addLessOrEqual(amount, carry.orElseThrow().quantity());
                    if (!relaxed) model.addLessOrEqual(source.date(), carry.orElseThrow().releasedBy()).onlyEnforceIf(on);
                }
                if (!relaxed && source.process() != null && need.process() != null)
                    model.addLessThan(ranks.get(source.process()), ranks.get(need.process())).onlyEnforceIf(on);
                incoming.computeIfAbsent(need, ignored -> new ArrayList<>()).add(amount);
                outgoing.computeIfAbsent(source, ignored -> new ArrayList<>()).add(amount);
                flows.add(new Flow(source, need, amount));
                if (flows.size() > MAX_MATERIAL_FLOWS) throw new ProductionPlanningIncomplete("production material graph exceeds retained capacity");
                if (source.process() == null && !need.root() && (!source.purchased() || basis.costing().isEmpty())) {
                    long price = basis.prices().getOrDefault(source.item(), 0L);
                    // Objective units are normalized independently from exact physical constraints.
                    long coefficient = basis.costing().isPresent()?price:price == Long.MAX_VALUE ? 100_000 : Math.max(1, (long) (100_000.0 * price / maximumPrice));
                    costs.addTerm(amount, coefficient);
                    if (basis.costing().isPresent()) inputExpense.addTerm(amount, price);
                }
            }
            model.addEquality(sum(incoming.getOrDefault(need, List.of())), need.quantity());
        }
        outgoing.forEach((source, values) -> model.addLessOrEqual(sum(values), source.quantity()));
        if (!relaxed) for (var work : works) if (basis.local().containsKey(work.process().id())) {
            var kinds = new ArrayList<Literal>();
            for (var kind : work.fuels().keySet()) {
                var external = flows.stream().filter(flow -> work.id().equals(flow.need().process()) && flow.need().fuel()
                        && flow.need().item().equals(kind) && flow.source().localScope() == null).map(Flow::quantity).toList();
                if (external.isEmpty()) continue;
                var selected = model.newBoolVar("external-fuel-kind"); kinds.add(selected);
                model.addEquality(sum(external), 0).onlyEnforceIf(selected.not());
            }
            if (!kinds.isEmpty()) model.addAtMostOne(kinds.toArray(Literal[]::new));
        }
        heldByAcceptedRoot.forEach((need, held) -> model.addEquality(sum(flows.stream()
                .filter(f -> f.need() == need && f.source().existing()).map(Flow::quantity).toList()), held));
    }
    @jdk.jfr.Name("io.farfrontier.palemirror.ProductionPlanSolve")
    @jdk.jfr.Label("Production plan optimization")
    @jdk.jfr.Category("Pale Mirror")
    static final class SolveEvent extends jdk.jfr.Event {
        String query, phase, status;
        int variables, constraints;
        long branches, conflicts;
        double objective, bound;
    }
    @jdk.jfr.Name("io.farfrontier.palemirror.ProductionPlanWitness")
    @jdk.jfr.Label("Production allocation witness")
    @jdk.jfr.Category("Pale Mirror")
    @jdk.jfr.Enabled(false)
    static final class WitnessEvent extends jdk.jfr.Event {
        String query;
        int stockKinds, localKinds, workers;
    }
    @jdk.jfr.Name("io.farfrontier.palemirror.ProductionPlanProblem")
    @jdk.jfr.Label("One incomplete production model")
    @jdk.jfr.Category("Pale Mirror")
    @jdk.jfr.Enabled(false)
    static final class ProblemEvent extends jdk.jfr.Event {
        String query, phase, protobufBase64, labourProperties;
        int variables, constraints;
        double maxSolveSeconds;
    }
    // Bounded distinct hard failures in the observed enabled period. Solver
    // calls made while recording is disabled reset this diagnostic budget.
    private static final Set<String> problemCaptured = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static boolean captureProblem(String query) {
        synchronized (problemCaptured) { return problemCaptured.size() < 8 && problemCaptured.add(query); }
    }
    private static void captureProblem(CpModel model, String phase, String query) {
        captureProblem(model, phase, query, null, 0);
    }
    private static void captureProblem(CpModel model, String phase, String query, CpSatLabourEnvelope labour, double maxSolveSeconds) {
        var problem = new ProblemEvent();
        if (!problem.isEnabled() || !captureProblem(query)) return;
        byte[] bytes = model.getBuilder().build().toByteArray();
        String companion = labour == null ? "" : labour.snapshot();
        if ((long) bytes.length + companion.length() * 2L > 2 * 1024 * 1024) return;
        problem.query = query; problem.phase = phase;
        problem.maxSolveSeconds = maxSolveSeconds;
        problem.variables = model.getBuilder().getVariablesCount(); problem.constraints = model.getBuilder().getConstraintsCount();
        problem.protobufBase64 = Base64.getEncoder().encodeToString(bytes); problem.labourProperties = companion; problem.commit();
    }
    private static CpSolverStatus run(CpSolver solver, CpModel model, String phase, String query) {
        var event = new SolveEvent(); event.phase = phase; event.query = query;
        event.variables = model.getBuilder().getVariablesCount(); event.constraints = model.getBuilder().getConstraintsCount();
        event.begin();
        var status = solver.solve(model);
        event.status = status.name(); event.branches = solver.numBranches(); event.conflicts = solver.numConflicts();
        event.objective = solver.objectiveValue(); event.bound = solver.bestObjectiveBound(); event.commit();
        var problem = new ProblemEvent();
        if (!problem.isEnabled()) problemCaptured.clear();
        else if (status == CpSolverStatus.UNKNOWN && phase.startsWith("joint-value")
                && solver.getParameters().getMaxTimeInSeconds() >= 1) captureProblem(model, phase, query);
        return status;
    }
    private static CpSolver solver() {
        var solver = new CpSolver();
        // Captured native models spent the whole short slice in probing.
        // Keep normal presolve, but let bounded attempts reach actual search.
        solver.getParameters().setNumSearchWorkers(1).setMaxTimeInSeconds(0.2).setRandomSeed(1).setCpModelProbingLevel(0);
        return solver;
    }
    record JointOutcome(Outcome outcome, Map<String, Long> quantities, String query) { }
    private record Root(ProductionChainAllocation.Goal goal, IntVar quantity, IntVar ready, Need need, int priority) { }
    static JointOutcome solveAll(ProductionChainAllocation.Basis basis, List<ProductionChainAllocation.Goal> accepted,
            List<ProductionChainAllocation.Request> requests, Map<String, List<SupplyPlanner.Arrival>> arrivals, Map<String, Long> reservations, Map<String, List<ProductionChainAllocation.Carry>> carry, boolean required) {
        return optimize(basis, accepted, requests.stream().map(r -> new ProductionChainAllocation.Goal(r.item(), r.maximum(), r.deadline(), r.allowed(), false, -1, carry.getOrDefault(r.item(), List.of()))).toList(),
                requests.stream().map(ProductionChainAllocation.Request::priority).toList(), arrivals, reservations, ignored -> solver(), required);
    }
    static Outcome solve(ProductionChainAllocation.Basis basis, List<ProductionChainAllocation.Goal> accepted,
            ProductionChainAllocation.Goal request, Map<String, List<SupplyPlanner.Arrival>> arrivals, Map<String, Long> reservations) {
        return optimize(basis, accepted, List.of(request), List.of(0), arrivals, reservations).outcome();
    }
    private Root root(ProductionChainAllocation.Goal request, int priority, Map<String, List<SupplyPlanner.Arrival>> arrivals) {
        long possible = request.fresh() ? 0 : sources.stream().filter(source -> source.process() == null
                && source.localScope() == null && source.item().equals(request.item())).mapToLong(Source::maximum).reduce(0L, Math::addExact);
        for (var p : processes) if (p.product().equals(request.item()) && request.allowed().contains(p.id()))
            possible = Math.addExact(possible, Math.multiplyExact(p.maximumBatches(), p.outputPerBatch()));
        possible = Math.addExact(possible, request.carry().stream().filter(carry -> !request.allowed().contains(carry.process())).mapToLong(ProductionChainAllocation.Carry::quantity).sum());
        var quantity = integer(Math.min(request.quantity(), possible), "requested:" + request.item());
        var ready = integer(Math.min(request.deadline(), horizon), "requested-ready");
        var need = new Need(request.item(), quantity, Math.min(request.quantity(), possible), ready, null, null, false, request.allowed(), request.fresh(), true, request.carry());
        needs.add(need); return new Root(request, quantity, ready, need, priority);
    }
    record Query(ProductionChainAllocation.Basis basis, List<ProductionChainAllocation.Goal> accepted,
            List<ProductionChainAllocation.Goal> requests, List<Integer> priorities,
            Map<String, List<SupplyPlanner.Arrival>> arrivals, Map<String, Long> reservations, boolean required)
            implements ProductionPlanningContinuation.Query<JointOutcome> {
        Query {
            accepted = List.copyOf(accepted); requests = List.copyOf(requests); priorities = List.copyOf(priorities);
            var copied = new TreeMap<String, List<SupplyPlanner.Arrival>>();
            arrivals.forEach((item, values) -> copied.put(item, List.copyOf(values)));
            arrivals = Map.copyOf(copied); reservations = Map.copyOf(reservations);
        }
        @Override public String label() { return requests.getFirst().item(); }
    }
    private static JointOutcome optimize(ProductionChainAllocation.Basis basis, List<ProductionChainAllocation.Goal> accepted,
            List<ProductionChainAllocation.Goal> requests, List<Integer> priorities,
            Map<String, List<SupplyPlanner.Arrival>> arrivals, Map<String, Long> reservations) {
        return optimize(basis, accepted, requests, priorities, arrivals, reservations, ignored -> solver());
    }
    static JointOutcome optimize(ProductionChainAllocation.Basis basis, List<ProductionChainAllocation.Goal> accepted,
            List<ProductionChainAllocation.Goal> requests, List<Integer> priorities,
            Map<String, List<SupplyPlanner.Arrival>> arrivals, Map<String, Long> reservations,
            java.util.function.Function<String, CpSolver> solvers) {
        return optimize(basis, accepted, requests, priorities, arrivals, reservations, solvers, false);
    }
    static JointOutcome optimize(ProductionChainAllocation.Basis basis, List<ProductionChainAllocation.Goal> accepted,
            List<ProductionChainAllocation.Goal> requests, List<Integer> priorities,
            Map<String, List<SupplyPlanner.Arrival>> arrivals, Map<String, Long> reservations,
            java.util.function.Function<String, CpSolver> solvers, boolean required) {
        var query = new Query(basis, accepted, requests, priorities, arrivals, reservations, required);
        return ProductionPlanningContinuation.evaluate(query, () -> new Calculation(query, solvers));
    }
    /** One retained optimizer, never shared between independent invocations.
     * Completing a phase returns to Pekko before the next native solve. */
    static final class Calculation implements ProductionPlanningContinuation.Calculation<JointOutcome> {
        // This bounds retained optimization state, not gameplay capacity. A
        // truncated event model publishes a lower bound, never a false maximum.
        private final Query query;
        // Diagnostic correlation only: never part of the memoization key or admission.
        private final String queryId = UUID.randomUUID().toString();
        private CpSatProductionPlanning draft;
        private CpSolver witness;
        private final java.util.function.Function<String, CpSolver> solvers;
        private List<Root> roots;
        private final List<Integer> priorities;
        private final Map<Integer, Long> achieved = new TreeMap<>();
        private final Map<Integer, Long> lowerBounds = new TreeMap<>();
        private int phase, slots = 1;
        private Long upper;
        private boolean coverageOptimal = true;
        private boolean releaseRefinement, costOptimal;
        // Most captured models finish within the normal 200 ms attempt. A
        // first UNKNOWN must not erase the whole invocation and repeatedly pay
        // the same short unsuccessful search. Retry only until a useful initial
        // witness exists, returning to the forecast scheduler between attempts.
        private double firstWitnessBudgetScale = 1;
        private JointOutcome retained, result;
        private ProductionPlanningIncomplete incomplete;
        private record Frame(CpSatProductionPlanning model, List<Root> roots) { }
        Calculation(Query query, java.util.function.Function<String, CpSolver> solvers) {
            Native.load(); this.solvers = solvers; this.query = query;
            priorities = List.copyOf(new TreeSet<>(query.priorities()));
            var frame = build(false); draft = frame.model(); roots = frame.roots();
        }
        private Frame build(boolean relaxed) {
            var all = new ArrayList<>(query.accepted()); all.addAll(query.requests());
            var model = new CpSatProductionPlanning(query.basis(), all, query.requests().getFirst(), query.arrivals(), query.reservations(), slots, relaxed);
            if (model.works.size() > MAX_BATCH_EVENTS) throw new ProductionPlanningIncomplete("production event model exceeds retained capacity");
            for (var goal : query.accepted()) {
                var need = new Need(goal.item(), model.model.newConstant(goal.quantity()), goal.quantity(),
                        model.model.newConstant(Math.min(goal.deadline(), model.horizon)), null, null, false, goal.allowed(), goal.fresh(), true, goal.carry());
                model.needs.add(need);
                if (goal.held() >= 0) model.heldByAcceptedRoot.put(need, goal.held());
            }
            var newRoots = new ArrayList<Root>();
            for (int i = 0; i < query.requests().size(); i++) newRoots.add(model.root(query.requests().get(i), query.priorities().get(i), query.arrivals()));
            model.connect();
            achieved.forEach((priority, value) -> model.model.addEquality(objective(newRoots, priority), value));
            lowerBounds.forEach((priority, value) -> model.model.addGreaterOrEqual(objective(newRoots, priority), value));
            return new Frame(model, newRoots);
        }
        private static LinearExpr objective(List<Root> roots, int priority) {
            var expression = LinearExpr.newBuilder();
            roots.stream().filter(root -> root.priority() == priority).forEach(root -> expression.addTerm(root.quantity(),
                    Math.max(1, 1_000_000L / Math.max(1, root.goal().quantity()))));
            return expression.build();
        }
        private long requestedObjective(int priority) {
            return roots.stream().filter(root -> root.priority() == priority)
                    .mapToLong(root -> Math.multiplyExact(root.goal().quantity(), Math.max(1, 1_000_000L / Math.max(1, root.goal().quantity())))).sum();
        }
        @Override public String nextPhase() {
            return phase < priorities.size() ? "priority:" + priorities.get(phase) + (upper == null ? "/material-bound" : "/events:" + slots
                    + (firstWitnessBudgetScale == 1 ? "" : "/budget-scale:" + firstWitnessBudgetScale))
                    : releaseRefinement ? "release-refinement" : "cost-refinement";
        }
        @Override public boolean complete() { return result != null || incomplete != null; }
        @Override public JointOutcome result() {
            if (incomplete != null) throw incomplete;
            if (result == null) throw new IllegalStateException("production calculation unfinished");
            return result;
        }
        private JointOutcome read(CpSolver solver, boolean optimal) {
            var quantities = new TreeMap<String, Long>();
            for (var root : roots) quantities.put(root.goal().item(), solver.value(root.quantity()));
            var first = roots.getFirst();
            return new JointOutcome(draft.read(solver, first.quantity(), first.ready(), first.need(), optimal, false, queryId), Map.copyOf(quantities), queryId);
        }
        private static JointOutcome unfinished(JointOutcome value) {
            var outcome = value.outcome();
            return new JointOutcome(new Outcome(outcome.quantity(), outcome.existingStock(), outcome.requestReady(), outcome.produced(), outcome.planned(), false, outcome.carry(), outcome.events(),outcome.monetaryCost(), outcome.releases(), outcome.footprint(), outcome.expenditure(), outcome.materialWitness()), value.quantities(), value.query());
        }
        private boolean expand() {
            int next = Math.multiplyExact(slots, 2);
            long events = draft.processes.stream().mapToLong(process -> Math.min(next,
                    Math.max(0, process.recipesAvailableBy(draft.horizon) - query.basis().used().getOrDefault(process.id(), 0L)))).sum();
            if (events > MAX_BATCH_EVENTS) return false;
            int previousSlots = slots; slots = next;
            try {
                var expanded = build(false); draft = expanded.model(); roots = expanded.roots(); witness = null;
                return true;
            } catch (ProductionPlanningIncomplete capacity) { slots = previousSlots; return false; }
        }
        @Override public boolean advance() {
            if (complete()) return true;
            if (phase < priorities.size()) {
                int priority = priorities.get(phase);
                if (upper == null) {
                    // Ignore calendars/dates and allow fuel mixtures only for
                    // an optimistic resource bound. This is never an executable
                    // witness. Matching it proves a compact event model enough.
                    upper = requestedObjective(priority);
                    try {
                        var bound = build(true); var expression = objective(bound.roots(), priority);
                        bound.model().model.maximize(expression);
                        var solver = solvers.apply("priority:" + priority); var status = run(solver, bound.model().model, "material-bound:" + priority, queryId);
                        if (status == CpSolverStatus.MODEL_INVALID) throw new IllegalArgumentException("invalid production bound: " + bound.model().model.validate());
                        if (status == CpSolverStatus.OPTIMAL || status == CpSolverStatus.FEASIBLE)
                            upper = (long) Math.ceil(solver.bestObjectiveBound());
                    } catch (ProductionPlanningIncomplete capacity) {
                        // An unavailable optimistic bound cannot erase useful
                        // execution. The requested amount is still an upper bound.
                    }
                    return false;
                }
                var expression = objective(roots, priority); draft.model.maximize(expression);
                var candidate = solvers.apply("priority:" + priority);
                if (candidate.getParameters().hasMaxTimeInSeconds())
                    candidate.getParameters().setMaxTimeInSeconds(candidate.getParameters().getMaxTimeInSeconds() * firstWitnessBudgetScale);
                var status = run(candidate, draft.model, "priority:" + priority + "/events:" + slots, queryId);
                if (draft.refineLabour(candidate, status)) return false;
                if (status == CpSolverStatus.MODEL_INVALID) throw new IllegalArgumentException("invalid production model: " + draft.model.validate());
                if (status == CpSolverStatus.INFEASIBLE) {
                    if (!draft.completeExpansion && expand()) return false;
                    incomplete = new ProductionPlanningIncomplete("accepted production needs a larger event model or changed obligations");
                    draft = null; roots.clear(); return true;
                }
                // A positive prefix is useful for ordinary production, but an
                // obligation still needs the whole group. Retain that prefix
                // while giving this exact captured model a bounded retry.
                if (query.required() && upper >= requestedObjective(priority) && firstWitnessBudgetScale < 10
                        && (status == CpSolverStatus.UNKNOWN || status == CpSolverStatus.FEASIBLE
                            && candidate.value(expression) < requestedObjective(priority))) {
                    if (status == CpSolverStatus.FEASIBLE && candidate.value(expression) > 0) {
                        witness = candidate; retained = read(candidate, false);
                        long value = candidate.value(expression);
                        lowerBounds.merge(priority, value, Math::max);
                        draft.model.addGreaterOrEqual(expression, value); draft.hint(candidate);
                    }
                    firstWitnessBudgetScale = Math.min(10, firstWitnessBudgetScale * 4);
                    return false;
                }
                if (status == CpSolverStatus.UNKNOWN || status == CpSolverStatus.FEASIBLE && candidate.value(expression) == 0) {
                    if (witness == null && retained == null) {
                        // At most 2 s with the production solver's 200 ms base.
                        // Already useful earlier priorities return immediately;
                        // they never wait for this escalation of a later goal.
                        if (firstWitnessBudgetScale < 10) {
                            firstWitnessBudgetScale = Math.min(10, firstWitnessBudgetScale * 4);
                            return false;
                        }
                        incomplete = new ProductionPlanningIncomplete("production search has no useful required-priority witness yet"); draft = null; roots.clear();
                        return true;
                    }
                    if (witness == null) { result = unfinished(retained); draft = null; roots.clear(); return true; }
                    coverageOptimal = false; phase = priorities.size();
                    return false;
                }
                witness = candidate; retained = read(candidate, false); firstWitnessBudgetScale = 1;
                long value = candidate.value(expression);
                // Expanded event models are supersets of the previous model.
                // A short search there must not discard an already feasible
                // quantity (native trace: optimal33 became feasible16).
                lowerBounds.merge(priority, value, Math::max);
                if (status == CpSolverStatus.OPTIMAL && value < upper && !draft.completeExpansion && expand()) return false;
                coverageOptimal &= status == CpSolverStatus.OPTIMAL && (value == upper || draft.completeExpansion);
                achieved.put(priority, value); draft.model.addEquality(expression, value); draft.hint(candidate);
                phase++; upper = null;
                return false;
            }
            var stage = releaseRefinement ? "release-refinement" : "cost-refinement";
            if (releaseRefinement) {
                var dates = LinearExpr.newBuilder();
                roots.forEach(root -> dates.add(root.ready()));
                draft.works.forEach(work -> dates.add(work.end()));
                draft.model.minimize(dates);
            } else {
                if (draft.basis.costing().isEmpty()) roots.forEach(root -> draft.costs.add(root.ready()));
                draft.model.minimize(draft.costs);
            }
            var refined = solvers.apply(stage); var status = run(refined, draft.model, stage, queryId);
            if (draft.refineLabour(refined, status)) return false;
            if (status == CpSolverStatus.OPTIMAL || status == CpSolverStatus.FEASIBLE) witness = refined;
            if (!releaseRefinement) {
                costOptimal = status == CpSolverStatus.OPTIMAL;
                if (draft.basis.costing().isPresent()) {
                    // Dates cannot be mixed with money. Improve release times
                    // in a separate bounded scheduler turn without giving up
                    // the retained monetary witness if that search times out.
                    draft.model.addLessOrEqual(draft.costs, witness.value(draft.costs));
                    draft.hint(witness); releaseRefinement = true;
                    return false;
                }
            }
            var quantities = new TreeMap<String, Long>();
            for (var root : roots) quantities.put(root.goal().item(), witness.value(root.quantity()));
            var first = roots.getFirst();
            result = new JointOutcome(draft.read(witness, first.quantity(), first.ready(), first.need(), coverageOptimal,
                    costOptimal, queryId), Map.copyOf(quantities), queryId);
            draft = null; witness = null; retained = null; roots.clear();
            return true;
        }
    }
    private void hint(CpSolver solver) {
        model.getBuilder().clearSolutionHint();
        // Later valid cuts may append auxiliary variables after this witness.
        // Its response has no values for those; leave them for the solver.
        for (int i = 0; i < Math.min(model.getBuilder().getVariablesCount(), solver.response().getSolutionCount()); i++) {
            var variable = model.getIntVarFromProtoIndex(i); model.addHint(variable, solver.value(variable));
        }
    }
    private void hintSchedule(ProductionChainAllocation incumbent) {
        var releases = new HashMap<String, ArrayDeque<ProductionChainAllocation.Release>>();
        // Active events form a prefix within each process. Preserve that order:
        // sorting by dates would lose the event associated with each batch.
        for (var release : incumbent.releases()) releases.computeIfAbsent(release.process(), ignored -> new ArrayDeque<>()).add(release);
        for (var work : works) {
            var sequence = releases.get(work.process().id());
            var release = sequence == null ? null : sequence.poll();
            model.addHint(work.active(), release == null ? 0 : 1);
            model.addHint(work.added(), release == null ? 0 : release.batches());
            model.addHint(work.start(), release == null ? 0 : release.startsAt());
            model.addHint(work.end(), release == null ? 0 : release.releasedAt());
            work.fuels().forEach((item, variable) -> model.addHint(variable, release == null ? 0 : release.fuels().getOrDefault(item, 0L)));
        }
    }
    /** Counterfactual worlds have independent feasibility. Share frozen service
     * values, not a requirement that an impossible journey also have a witness.
     * Each existing calculation retains its own model/witness across yields. */
    static final class PortfolioComparisonCalculation implements ProductionPlanningContinuation.Calculation<ProductionPortfolioChoice.Result> {
        private final ProductionPortfolioChoice.Query query;
        private final PortfolioCalculation[] calculations = new PortfolioCalculation[2];
        private final ProductionPortfolioChoice.Result[] results = new ProductionPortfolioChoice.Result[2];
        private final String id = UUID.randomUUID().toString();
        private int cursor;
        private ProductionPortfolioChoice.Result result;
        PortfolioComparisonCalculation(ProductionPortfolioChoice.Query query) {
            if (query.alternatives().size() != 2) throw new IllegalArgumentException("two counterfactual programmes required");
            this.query = query;
        }
        @Override public boolean complete() { return result != null; }
        @Override public String nextPhase() { return "alternative:" + cursor + ":" + (calculations[cursor] == null ? "prepare" : calculations[cursor].nextPhase()); }
        @Override public ProductionPortfolioChoice.Result result() {
            if (result == null) throw new IllegalStateException("unfinished portfolio comparison");
            return result;
        }
        @Override public boolean advance() {
            if (complete()) return true;
            int index = cursor;
            try {
                if (calculations[index] == null) calculations[index] = new PortfolioCalculation(
                        new ProductionPortfolioChoice.Query(List.of(query.alternatives().get(index)), query.values()));
                if (calculations[index].advance()) results[index] = calculations[index].result();
            } catch (ProductionPlanningIncomplete bounded) {
                var retained = capturedIncumbent(query.alternatives().get(index), query.values());
                results[index] = new ProductionPortfolioChoice.Result(0, List.of(retained), retained.feasible(), false, Optional.empty(), id);
            }
            if (results[index] != null) calculations[index] = null;
            if (results[0] != null && results[1] != null) {
                var alternatives = List.of(results[0].alternatives().getFirst(), results[1].alternatives().getFirst());
                int selected = ProductionPortfolioChoice.compare(alternatives.get(1), alternatives.get(0)) > 0 ? 1 : 0;
                boolean witnessed = alternatives.get(selected).feasible();
                boolean optimal = witnessed;
                for (int i = 0; i < 2; i++) optimal &= results[i].optimal()
                        || alternatives.get(i).feasibility() == ProductionPortfolioChoice.Feasibility.INFEASIBLE;
                result = new ProductionPortfolioChoice.Result(selected, alternatives, witnessed, optimal, Optional.empty(), id);
                return true;
            }
            cursor = results[1 - index] == null ? 1 - index : index;
            return false;
        }
    }
    private static ProductionPortfolioChoice.Evaluation capturedIncumbent(ProductionPortfolioChoice.Alternative alternative, Map<String, Long> values) {
        if (!alternative.production().incumbentFeasible)
            return ProductionPortfolioChoice.Evaluation.unavailable(ProductionPortfolioChoice.Feasibility.UNKNOWN, alternative.essentialServices());
        var allocation = alternative.production().incumbent;
        long service = alternative.service(allocation, values);
        long cost = allocation.next().expenditure().orElseThrow().total();
        long useExpense = alternative.useExpense(allocation);
        alternative.production().purchaseOptions.validate(allocation.purchases());
        long purchaseCash = allocation.purchases().stream().mapToLong(ProductionPurchaseOptions.Choice::cash).reduce(0L, Math::addExact);
        long purchaseEconomic = allocation.purchases().stream().mapToLong(ProductionPurchaseOptions.Choice::economic).reduce(0L, Math::addExact);
        long score = Math.subtractExact(Math.subtractExact(Math.subtractExact(Math.addExact(service, alternative.cash()), cost), useExpense), purchaseEconomic);
        return new ProductionPortfolioChoice.Evaluation(allocation, service, Math.subtractExact(alternative.cash(), purchaseCash), cost,
                useExpense, purchaseEconomic - purchaseCash, score, alternative.capabilityService(allocation), alternative.continuityService(allocation), Map.of(),
                alternative.essentialServices(), alternative.essentialCoverage(allocation.quantities()), alternative.earlyCoverage(allocation));
    }
    /** One captured programme. Every hard need and optional purchase belongs to
     * this world; no other alternative can make its material flow infeasible. */
    static final class PortfolioCalculation implements ProductionPlanningContinuation.Calculation<ProductionPortfolioChoice.Result> {
        private record PurchaseVariables(ProductionPurchaseOptions.Lot lot, int tariff, IntVar quantity) { }
        private record Purchases(List<PurchaseVariables> variables, LinearExpr cash, LinearExpr economic) { }
        private record Frame(ProductionPortfolioChoice.Alternative alternative, CpSatProductionPlanning draft,
                List<Root> roots, LinearExpr service, LinearExpr useExpense, LinearExpr essential, LinearExpr capability, LinearExpr continuity, LinearExpr score, IntVar zero,
                Map<String, Map<String, IntVar>> serviceAssignments, Purchases purchases, Map<String, IntVar> timely) { }
        private final ProductionPortfolioChoice.Query query;
        private final java.util.function.Function<String, CpSolver> solvers;
        private final String id = UUID.randomUUID().toString();
        private String invocation = id;
        private CpModel model = new CpModel();
        private final List<Frame> frames = new ArrayList<>();
        private LinearExpr objective;
        private IntVar essentialObjective;
        private CpSolver witness;
        private ProductionPortfolioChoice.Result result;
        private ProductionPortfolioChoice.Result retainedWitness;
        private int phase = -1;
        private final boolean relaxed;
        private final boolean valueCheckpoints;
        private final int eventSlots;
        private final boolean hasEssential;
        private final long earlyScale, foodScale, availabilityScale;
        private PortfolioCalculation expanded;
        private double scale = 1, upper = Double.POSITIVE_INFINITY;
        private boolean optimal;
        private boolean essentialOptimal;
        private boolean infeasibleRelaxation;
        private double essentialUpper = Double.POSITIVE_INFINITY;
        /** Reuse an assessed relaxation across event expansion of the SAME problem.
         * A stronger incumbent may permit a tighter bound: a merely conservative
         * old ceiling can otherwise cause needless event expansion. UNKNOWN is an
         * assessed outcome, not a missing assessment. No native model is retained. */
        private record Bound(CpSolverStatus status, double ceiling, ProductionPortfolioChoice.Query problem,
                             double monetaryCeilingAtAssessment) {
            static Bound observed(CpSolverStatus status, CpSolver solver, ProductionPortfolioChoice.Query problem, double monetaryCeiling) {
                return new Bound(status, status == CpSolverStatus.FEASIBLE || status == CpSolverStatus.OPTIMAL
                        ? Math.ceil(solver.bestObjectiveBound()) : Double.POSITIVE_INFINITY, problem, monetaryCeiling);
            }
        }
        private record Bounds(Bound essential, Bound monetary) {
            static final Bounds NONE = new Bounds(null, null);
            Bounds forProblem(ProductionPortfolioChoice.Query problem, double monetaryCeiling) {
                return new Bounds(essential != null && essential.problem().equals(problem)
                        && Double.compare(essential.monetaryCeilingAtAssessment(), monetaryCeiling) == 0 ? essential : null,
                        monetary != null && monetary.problem().equals(problem) ? monetary : null);
            }
            boolean infeasible() { return essential != null && essential.status() == CpSolverStatus.INFEASIBLE
                    || monetary != null && monetary.status() == CpSolverStatus.INFEASIBLE; }
        }
        private Bounds bounds;
        PortfolioCalculation(ProductionPortfolioChoice.Query query) {
            this(query, ignored -> solver());
        }
        PortfolioCalculation(ProductionPortfolioChoice.Query query, boolean valueCheckpoints) {
            this(query, ignored -> solver(), valueCheckpoints);
        }
        PortfolioCalculation(ProductionPortfolioChoice.Query query, java.util.function.Function<String, CpSolver> solvers) {
            this(query, solvers, false);
        }
        PortfolioCalculation(ProductionPortfolioChoice.Query query, java.util.function.Function<String, CpSolver> solvers, boolean valueCheckpoints) {
            this(query, false, 1, Double.POSITIVE_INFINITY, Bounds.NONE, solvers, valueCheckpoints);
        }
        private PortfolioCalculation(ProductionPortfolioChoice.Query query, boolean relaxed, int eventSlots, double upper, Bounds inheritedBounds,
                java.util.function.Function<String, CpSolver> solvers, boolean valueCheckpoints) {
            Native.load(); this.query = query; this.solvers = Objects.requireNonNull(solvers);
            this.valueCheckpoints = valueCheckpoints;
            if (query.alternatives().size() != 1) throw new IllegalArgumentException("one physical programme per calculation");
            this.relaxed = relaxed; this.eventSlots = eventSlots; bounds = inheritedBounds.forProblem(query, upper);
            this.upper = Math.min(upper, bounds.monetary() == null ? Double.POSITIVE_INFINITY : bounds.monetary().ceiling());
            essentialUpper = bounds.essential() == null ? Double.POSITIVE_INFINITY : bounds.essential().ceiling();
            long capabilityMaximum = query.alternatives().stream().mapToLong(ProductionPortfolioChoice.Alternative::maximumCapability).max().orElse(0);
            long continuityMaximum = query.alternatives().stream().mapToLong(ProductionPortfolioChoice.Alternative::maximumContinuity).max().orElse(0);
            availabilityScale = Math.addExact(continuityMaximum, 1);
            foodScale = Math.multiplyExact(Math.addExact(capabilityMaximum, 1), availabilityScale);
            long foodMaximum = query.alternatives().getFirst().essentialServices().values().stream().reduce(0L, Math::addExact);
            earlyScale = Math.multiplyExact(Math.addExact(foodMaximum, 1), foodScale);
            long earlyMaximum = query.alternatives().getFirst().maximumEarly();
            hasEssential = earlyMaximum > 0 || capabilityMaximum > 0 || continuityMaximum > 0 || foodMaximum > 0;
            essentialOptimal = !hasEssential;
            if (relaxed) phase = 0;
            else if (hasEssential) phase = bounds.essential() == null ? -3 : -2;
            else phase = bounds.monetary() == null ? -1 : 0;
            for (var alternative : query.alternatives()) frames.add(build(alternative));
            var scores = new ArrayList<IntVar>();
            long scoreLower = hasEssential ? Long.MAX_VALUE : Long.MIN_VALUE, scoreUpper = Long.MIN_VALUE;
            for (var frame : frames) {
                long incumbent = incumbent(frame).score();
                // Every service quantity is capped and expenditure is
                // nonnegative. Reuse the same frozen values as the objective;
                // a technical Long.MAX_VALUE domain obscures these bounds.
                var ceiling = java.math.BigInteger.valueOf(frame.alternative().cash());
                for (var limit : frame.alternative().serviceLimits().entrySet())
                    ceiling = ceiling.add(java.math.BigInteger.valueOf(limit.getValue())
                            .multiply(java.math.BigInteger.valueOf(frame.alternative().value(limit.getKey(), query.values()))));
                for (var demand : frame.alternative().serviceDemands())
                    ceiling = ceiling.add(java.math.BigInteger.valueOf(demand.maximumValue(query.values())));
                long maximum = ceiling.min(java.math.BigInteger.valueOf(Long.MAX_VALUE / 8)).longValueExact();
                if (frame.alternative().production().incumbentFeasible && incumbent > maximum) throw new IllegalArgumentException("portfolio incumbent exceeds finite monetary score capacity");
                long minimum = hasEssential || !frame.alternative().production().incumbentFeasible ? lowerBound(frame.score()) : incumbent;
                var variable = model.newIntVar(minimum, maximum, "portfolio-score");
                model.addEquality(variable, frame.score()); scores.add(variable);
                scoreLower = minimum;
                scoreUpper = Math.max(scoreUpper, maximum);
                if (hasEssential && frame.alternative().production().incumbentFeasible) retain(frame.essential(), frame.score(), incumbent(frame));
            }
            var selectedScore = model.newIntVar(scoreLower, scoreUpper, "portfolio-value");
            long essentialMaximum = Math.addExact(Math.multiplyExact(earlyScale, earlyMaximum), Math.addExact(Math.multiplyExact(foodScale, foodMaximum), Math.addExact(Math.multiplyExact(availabilityScale, capabilityMaximum), continuityMaximum)));
            essentialObjective = model.newIntVar(0, essentialMaximum, "portfolio-essential");
            model.addEquality(selectedScore, scores.getFirst());
            model.addEquality(essentialObjective, frames.getFirst().essential());
            objective = LinearExpr.term(selectedScore, 2);
            if (frames.getFirst().alternative().production().incumbentFeasible) {
                if (hasEssential) retain(essentialObjective, selectedScore, incumbent(frames.getFirst()));
                else model.addGreaterOrEqual(objective, Math.multiplyExact(incumbent(frames.getFirst()).score(), 2));
            }
            constrainUpperBound();
        }
        private boolean refineLabour(CpSolver solver, CpSolverStatus status) {
            boolean changed = false;
            for (var frame : frames) changed |= frame.draft().refineLabour(solver, status);
            return changed;
        }
        private long lowerBound(LinearExpr expression) {
            var bound = java.math.BigInteger.valueOf(expression.getOffset());
            for (int term = 0; term < expression.numElements(); term++) {
                long coefficient = expression.getCoefficient(term);
                var variable = model.getBuilder().getVariables(expression.getVariableIndex(term));
                long extreme = coefficient >= 0 ? variable.getDomain(0) : variable.getDomain(variable.getDomainCount() - 1);
                bound = bound.add(java.math.BigInteger.valueOf(coefficient).multiply(java.math.BigInteger.valueOf(extreme)));
            }
            return bound.longValueExact();
        }
        /** More essential service may cost more money. At the same service
         * level the complete incumbent must still remain available. */
        private void retain(LinearArgument essential, LinearArgument score, ProductionPortfolioChoice.Evaluation incumbent) {
            long minimum = Math.addExact(Math.multiplyExact(earlyScale, incumbent.earlyService()), Math.addExact(Math.multiplyExact(foodScale, incumbent.essentialService()), Math.addExact(Math.multiplyExact(availabilityScale, incumbent.capabilityService()), incumbent.continuityService())));
            model.addGreaterOrEqual(essential, minimum);
            var improved = model.newBoolVar("essential-improved");
            model.addGreaterOrEqual(essential, Math.addExact(minimum, 1)).onlyEnforceIf(improved);
            model.addEquality(essential, minimum).onlyEnforceIf(improved.not());
            model.addGreaterOrEqual(score, incumbent.score()).onlyEnforceIf(improved.not());
        }
        private void constrainUpperBound() {
            // The relaxed material model already bounds this same objective.
            // Apply it to search, rather than using it only after a solution.
            if (Double.isFinite(upper) && Math.abs(upper) < 0x1.0p53)
                model.addLessOrEqual(objective, (long) Math.ceil(upper));
        }
        private Frame build(ProductionPortfolioChoice.Alternative alternative) {
            var problem = alternative.production();
            var events = problem.retainedEvents;
            var requests = problem.requests.stream().map(request -> new ProductionChainAllocation.Goal(request.item(), request.maximum(),
                    request.deadline(), request.allowed(), false, -1, List.of(), events)).toList();
            var goals = new ArrayList<>(problem.accepted); goals.addAll(requests);
            var draft = new CpSatProductionPlanning(model, problem.basis, goals, requests.isEmpty() ? null : requests.getFirst(),
                    problem.arrivals, problem.reservations, eventSlots, relaxed,
                    problem.purchaseOptions.lots().stream().mapToLong(lot -> lot.offer().deliveryTicks()).max().orElse(0));
            var purchases = purchases(draft, problem.purchaseOptions);
            for (var minimum : problem.productionMinima) {
                var throughput = LinearExpr.newBuilder();
                long prior = 0;
                for (var entry : minimum.processes().entrySet()) {
                    var count = draft.counts.get(entry.getKey());
                    if (count != null) throughput.addTerm(count, entry.getValue());
                    prior = Math.addExact(prior, Math.multiplyExact(problem.basis.used().getOrDefault(entry.getKey(), 0L), entry.getValue()));
                }
                model.addGreaterOrEqual(throughput, Math.addExact(prior, minimum.quantity()));
            }
            var household = Collections.newSetFromMap(new IdentityHashMap<Need, Boolean>());
            for (int index = 0; index < problem.accepted.size(); index++) {
                var goal = problem.accepted.get(index);
                var need = new Need(goal.item(), model.newConstant(goal.quantity()), goal.quantity(), model.newConstant(Math.min(goal.deadline(), draft.horizon)),
                        null, null, false, goal.allowed(), goal.fresh(), true, goal.carry());
                draft.needs.add(need);
                if (problem.consumerGoals.contains(index)) household.add(need);
                if (goal.held() >= 0) draft.heldByAcceptedRoot.put(need, goal.held());
            }
            var roots = new ArrayList<Root>();
            for (var request : requests) roots.add(draft.root(request, 0, problem.arrivals));
            roots.forEach(root -> household.add(root.need()));
            draft.connect();
            var timely = new TreeMap<String, IntVar>();
            var early = LinearExpr.newBuilder();
            alternative.earlyServices().forEach((item, requirement) -> {
                var available = LinearExpr.newBuilder();
                for (var flow : draft.flows) if (household.contains(flow.need()) && item.equals(flow.need().item())) {
                    if (flow.source().date() instanceof IntVar date && date.getDomain().max() <= requirement.withinTicks()) available.add(flow.quantity());
                    else if (!(flow.source().date() instanceof IntVar date) || date.getDomain().min() <= requirement.withinTicks()) {
                        var onTime = model.newBoolVar("household-flow-on-time");
                        var credit = draft.integer(Math.min(flow.source().maximum(), flow.need().maximum()), "timely-household-flow");
                        model.addLessOrEqual(flow.source().date(), requirement.withinTicks()).onlyEnforceIf(onTime);
                        model.addGreaterThan(flow.source().date(), requirement.withinTicks()).onlyEnforceIf(onTime.not());
                        model.addEquality(credit, flow.quantity()).onlyEnforceIf(onTime);
                        model.addEquality(credit, 0).onlyEnforceIf(onTime.not()); available.add(credit);
                    }
                }
                var own = draft.integer(requirement.quantity(), "timely-household:" + item);
                model.addMinEquality(own, new LinearArgument[]{available, model.newConstant(requirement.quantity())}); timely.put(item, own);
                var served = draft.integer(requirement.quantity(), "early-service:" + item);
                model.addMinEquality(served, new LinearArgument[]{LinearExpr.affine(own, 1, alternative.earlyCredits().getOrDefault(item, 0L)), model.newConstant(requirement.quantity())});
                early.add(served);
            });
            var service = LinearExpr.newBuilder();
            var useExpense = LinearExpr.newBuilder();
            var capability = LinearExpr.newBuilder().add(alternative.capabilityCredit());
            var continuity = LinearExpr.newBuilder().add(alternative.continuityCredit());
            var essential = LinearExpr.newBuilder();
            for (var limit : alternative.serviceLimits().entrySet()) {
                long value = alternative.value(limit.getKey(), query.values()); if (value == 0) continue;
                var amount = LinearExpr.newBuilder().add(alternative.serviceCredits().getOrDefault(limit.getKey(), 0L))
                        .add(problem.fixedConsumer.getOrDefault(limit.getKey(), 0L));
                roots.stream().filter(root -> root.goal().item().equals(limit.getKey())).forEach(root -> amount.add(root.quantity()));
                var served = draft.integer(limit.getValue(), "portfolio-served:" + limit.getKey());
                model.addMinEquality(served, new LinearArgument[]{amount, model.newConstant(limit.getValue())});
                service.addTerm(served, value);
            }
            var assignments = new TreeMap<String, Map<String, IntVar>>();
            var assignedByProduct = new TreeMap<String, LinearExprBuilder>();
            var locallyAssigned = new TreeMap<String, LinearExprBuilder>();
            for (var demand : alternative.serviceDemands()) {
                var assigned = new TreeMap<String, IntVar>();
                for (var option : new TreeMap<>(demand.optionLimits()).entrySet()) {
                    var quantity = draft.integer(option.getValue(), "service-assigned:" + demand.key() + ":" + option.getKey());
                    assigned.put(option.getKey(), quantity);
                    assignedByProduct.computeIfAbsent(option.getKey(), ignored -> LinearExpr.newBuilder()).add(quantity);
                    if (demand.localOnlyOptions().contains(option.getKey()))
                        locallyAssigned.computeIfAbsent(option.getKey(), ignored -> LinearExpr.newBuilder()).add(quantity);
                }
                assignments.put(demand.key(), Map.copyOf(assigned));
                var metrics = new ArrayList<LinearArgument>();
                for (var metric : demand.metrics()) {
                    IntVar remaining = model.newConstant(metric.maximum());
                    var valued = LinearExpr.newBuilder();
                    for (var contribution : metric.ordered()) {
                        var credit = contribution.getValue();
                        long maximum = Math.min(metric.maximum(), Math.multiplyExact(demand.optionLimits().get(contribution.getKey()), credit.unitsPerItem()));
                        var used = draft.integer(maximum, "service-credit:" + demand.key() + ":" + metric.key());
                        model.addMinEquality(used, new LinearArgument[]{remaining, LinearExpr.term(assigned.get(contribution.getKey()), credit.unitsPerItem())});
                        var nextRemaining = draft.integer(metric.maximum(), "service-remaining:" + demand.key() + ":" + metric.key());
                        model.addEquality(nextRemaining, LinearExpr.newBuilder().add(remaining).addTerm(used, -1));
                        remaining = nextRemaining;
                        valued.addTerm(used, metric.value().value(query.values()));
                        useExpense.addTerm(used, credit.expensePerUnit());
                        if (metric.minimum() == ProductionServiceDemand.Minimum.AVAILABILITY) capability.add(used);
                        if (metric.minimum() == ProductionServiceDemand.Minimum.CONTINUITY) continuity.add(used);
                    }
                    if (metric.independentBenefit()) service.add(valued); else metrics.add(valued.build());
                }
                var value = draft.integer(demand.maximumValue(query.values()), "service-value:" + demand.key());
                if (metrics.isEmpty()) model.addEquality(value, 0);
                else model.addMaxEquality(value, metrics.toArray(LinearArgument[]::new));
                service.add(value);
            }
            // An actual output can be assigned once across household services.
            // Hard loading/earlier goals keep their separate physical custody;
            // only this frame's additional consumer roots can fund service.
            assignedByProduct.forEach((item, assigned) -> {
                var output = LinearExpr.newBuilder();
                roots.stream().filter(root -> root.goal().item().equals(item)).forEach(root -> output.add(root.quantity()));
                model.addEquality(assigned, output);
            });
            locallyAssigned.forEach((item, assigned) -> {
                var consumerNeeds = Collections.newSetFromMap(new IdentityHashMap<Need, Boolean>());
                roots.stream().filter(root -> root.goal().item().equals(item)).forEach(root -> consumerNeeds.add(root.need()));
                var produced = LinearExpr.newBuilder();
                draft.flows.stream().filter(flow -> flow.source().process() != null && consumerNeeds.contains(flow.need()))
                        .forEach(flow -> produced.add(flow.quantity()));
                // Production used by an earlier load cannot also stand in for
                // a purchased item assigned to a local-only consumer pool.
                model.addLessOrEqual(assigned, produced);
            });
            for (var requirement : alternative.essentialServices().entrySet()) {
                String item = requirement.getKey(); long maximum = Math.min(requirement.getValue(), alternative.serviceLimits().get(item));
                var amount = LinearExpr.newBuilder().add(alternative.serviceCredits().getOrDefault(item, 0L))
                        .add(problem.fixedConsumer.getOrDefault(item, 0L));
                roots.stream().filter(root -> root.goal().item().equals(item)).forEach(root -> amount.add(root.quantity()));
                var served = draft.integer(maximum, "essential-served:" + item);
                model.addMinEquality(served, new LinearArgument[]{amount, model.newConstant(maximum)});
                essential.add(served);
            }
            var score = LinearExpr.newBuilder().add(service).add(alternative.cash()).addTerm(draft.costs, -1)
                    .addTerm(useExpense, -1).addTerm(purchases.economic(), -1).build();
            for (var root : roots) model.addHint(root.quantity(), Math.max(0, problem.incumbent.quantities().getOrDefault(root.goal().item(), 0L)
                    - problem.fixedConsumer.getOrDefault(root.goal().item(), 0L)));
            for (var process : problem.incumbent.next().plannedProcesses()) {
                var count = draft.counts.get(process.process());
                if (count != null) model.addHint(count, Math.addExact(problem.basis.used().getOrDefault(process.process(), 0L), process.batches()));
            }
            // Reuse the same frame's complete captured release schedule, not
            // just its totals. These are hints; all physical constraints remain.
            draft.hintSchedule(problem.incumbent.next());
            for (var variable : purchases.variables()) {
                long quantity = problem.incumbent.purchases().stream().filter(selected -> selected.lot().equals(variable.lot())
                        && selected.tariff() == variable.tariff()).mapToLong(ProductionPurchaseOptions.Choice::quantity).sum();
                model.addHint(variable.quantity(), quantity);
            }
            return new Frame(alternative, draft, List.copyOf(roots), service.build(), useExpense.build(), LinearExpr.newBuilder().addTerm(early, earlyScale).addTerm(essential, foodScale).addTerm(capability, availabilityScale).add(continuity).build(), capability.build(), continuity.build(), score, model.newConstant(0), Map.copyOf(assignments), purchases, Map.copyOf(timely));
        }
        private Purchases purchases(CpSatProductionPlanning draft, ProductionPurchaseOptions options) {
            var variables = new ArrayList<PurchaseVariables>();
            var cash = LinearExpr.newBuilder(); var economic = LinearExpr.newBuilder();
            var groups = new TreeMap<String, List<BoolVar>>();
            long invoiceRows = 0;
            for (var lot : options.lots()) {
                var offer = lot.offer();
                var quantities = LinearExpr.newBuilder(); var modes = new ArrayList<BoolVar>();
                for (int index = 0; index < offer.transport().options().size(); index++) {
                    var tariff = offer.transport().options().get(index);
                    long maximum = Math.min(offer.quantity(), tariff.capacity());
                    if (offer.deliveryTicks() > draft.horizon || lot.exactQuantity() && maximum < offer.quantity()) continue;
                    var active = model.newBoolVar("purchase-mode:" + offer.id() + ":" + index);
                    var quantity = draft.integer(maximum, "purchase-quantity:" + offer.id());
                    if (lot.exactQuantity()) model.addEquality(quantity, LinearExpr.term(active, offer.quantity()));
                    else {
                        model.addGreaterOrEqual(quantity, 1).onlyEnforceIf(active);
                        model.addEquality(quantity, 0).onlyEnforceIf(active.not());
                    }
                    quantities.add(quantity); modes.add(active);
                    variables.add(new PurchaseVariables(lot, index, quantity));
                    cash.addTerm(quantity, offer.cashPerItem()); economic.addTerm(quantity, offer.deliveredCostPerItem());
                    if (lot.exactQuantity()) {
                        var cost = tariff.quote(offer.quantity());
                        cash.addTerm(active, cost.cash()); economic.addTerm(active, cost.economic());
                    } else if (tariff.perUnitInvoice()) {
                        invoiceRows = Math.addExact(invoiceRows, maximum + 1);
                        if (invoiceRows > MAX_MATERIAL_FLOWS)
                            throw new ProductionPlanningIncomplete("purchase invoice model exceeds retained capacity");
                        long maximumCash = 0, maximumEconomic = 0;
                        var rows = new ArrayList<long[]>();
                        for (long q = 0; q <= maximum; q++) {
                            var cost = tariff.quote(q);
                            rows.add(new long[]{q, cost.cash(), cost.economic()});
                            maximumCash = Math.max(maximumCash, cost.cash()); maximumEconomic = Math.max(maximumEconomic, cost.economic());
                        }
                        var freightCash = draft.integer(maximumCash, "purchase-freight-cash:" + offer.id());
                        var freightEconomic = draft.integer(maximumEconomic, "purchase-freight-value:" + offer.id());
                        model.addAllowedAssignments(new IntVar[]{quantity, freightCash, freightEconomic}).addTuples(rows.toArray(long[][]::new));
                        cash.add(freightCash); economic.add(freightEconomic);
                    } else {
                        var charges = draft.integer(Math.ceilDiv(maximum, tariff.unitsPerCharge()), "purchase-charges:" + offer.id());
                        model.addLessOrEqual(quantity, LinearExpr.term(charges, tariff.unitsPerCharge()));
                        model.addGreaterOrEqual(quantity, LinearExpr.newBuilder().addTerm(charges, tariff.unitsPerCharge()).add(1 - tariff.unitsPerCharge()));
                        cash.addTerm(charges, tariff.cashCharge()); economic.addTerm(charges, tariff.economicCharge());
                    }
                }
                model.addLessOrEqual(sum(modes), 1);
                offer.preparationGroup().ifPresent(group -> groups.computeIfAbsent(group.value(), ignored -> new ArrayList<>()).addAll(modes));
                if (!modes.isEmpty()) draft.sources.add(new Source(offer.item(), quantities.build(), offer.quantity(),
                        model.newConstant(offer.deliveryTicks()), null, null, false, false, true));
            }
            groups.values().forEach(group -> model.addLessOrEqual(sum(group), 1));
            model.addLessOrEqual(cash, options.cashLimit());
            return new Purchases(List.copyOf(variables), cash.build(), economic.build());
        }
        private ProductionPortfolioChoice.Evaluation incumbent(Frame frame) { return capturedIncumbent(frame.alternative(), query.values()); }
        /** Restricted event counts cannot prove the whole programme impossible.
         * Without a seed, expand the same captured problem before refusing it. */
        private boolean finishWithoutWitness(CpSolverStatus status) {
            if (status == CpSolverStatus.INFEASIBLE && !infeasibleRelaxation && frames.stream().anyMatch(frame -> !frame.draft().completeExpansion)) {
                int retained = frames.stream().flatMap(frame -> frame.alternative().production().retainedEvents.values().stream())
                        .mapToInt(Integer::intValue).max().orElse(1);
                int next = Math.multiplyExact(Math.max(eventSlots, retained), 2);
                if (next <= MAX_BATCH_EVENTS) try {
                    expanded = new PortfolioCalculation(query, false, next, upper, bounds, solvers, valueCheckpoints);
                    expanded.invocation = invocation;
                    frames.clear(); witness = null; model = null; objective = null; essentialObjective = null;
                    return false;
                } catch (ProductionPlanningIncomplete bounded) { /* Unknown at the retained event/flow bound. */ }
                status = CpSolverStatus.UNKNOWN;
            }
            var retained = incumbent(frames.getFirst());
            if (!retained.feasible() && status == CpSolverStatus.INFEASIBLE)
                retained = ProductionPortfolioChoice.Evaluation.unavailable(ProductionPortfolioChoice.Feasibility.INFEASIBLE, query.alternatives().getFirst().essentialServices());
            result = new ProductionPortfolioChoice.Result(0, List.of(retained), retained.feasible(), false, Optional.empty(), id);
            return true;
        }
        private List<ProductionPortfolioChoice.Evaluation> readEvaluations(CpSolver solver) {
            var evaluated = new ArrayList<ProductionPortfolioChoice.Evaluation>();
            for (var frame : frames) {
                var quantities = new TreeMap<String, Long>();
                frame.roots().forEach(root -> quantities.put(root.goal().item(), solver.value(root.quantity())));
                var first = frame.roots().isEmpty() ? null : frame.roots().getFirst();
                var outcome = frame.draft().read(solver, first == null ? frame.zero() : first.quantity(), first == null ? frame.zero() : first.ready(),
                        first == null ? null : first.need(), false, false, id, invocation);
                var assignments = new TreeMap<String, Map<String, Long>>();
                frame.serviceAssignments().forEach((service, options) -> {
                    var assigned = new TreeMap<String, Long>();
                    options.forEach((item, quantity) -> { if (solver.value(quantity) > 0) assigned.put(item, solver.value(quantity)); });
                    assignments.put(service, Map.copyOf(assigned));
                });
                var purchases = frame.purchases().variables().stream().filter(value -> solver.value(value.quantity()) > 0)
                        .map(value -> new ProductionPurchaseOptions.Choice(value.lot(), solver.value(value.quantity()), value.tariff())).toList();
                var allocation = frame.alternative().production().selection(outcome, quantities, id, purchases).withServiceAssignments(assignments);
                if (!frame.timely().isEmpty()) {
                    var early = new TreeMap<String, Long>(); frame.timely().forEach((item, quantity) -> early.put(item, solver.value(quantity)));
                    allocation = allocation.withNearTerm(early);
                }
                long purchaseCash = solver.value(frame.purchases().cash());
                evaluated.add(new ProductionPortfolioChoice.Evaluation(allocation, solver.value(frame.service()), Math.subtractExact(frame.alternative().cash(), purchaseCash),
                        outcome.monetaryCost(), solver.value(frame.useExpense()), solver.value(frame.purchases().economic()) - purchaseCash,
                        solver.value(frame.score()), solver.value(frame.capability()), solver.value(frame.continuity()), frame.draft().materials(solver),
                        frame.alternative().essentialServices(), frame.alternative().essentialCoverage(allocation.quantities()), frame.alternative().earlyCoverage(allocation)));
            }
            return List.copyOf(evaluated);
        }
        private ProductionPortfolioChoice.Result readCheckpoint(CpSolver solver) {
            return new ProductionPortfolioChoice.Result(0, readEvaluations(solver), true, false,
                    Double.isFinite(upper) ? Optional.of(Math.floor((upper + 1) / 2)) : Optional.empty(), id);
        }
        private void retainCheckpoint(ProductionPortfolioChoice.Result next) {
            if (retainedWitness == null || ProductionPortfolioChoice.compare(next.alternatives().getFirst(),
                    retainedWitness.alternatives().getFirst()) > 0) retainedWitness = next;
        }
        @Override public String nextPhase() { return expanded != null ? expanded.nextPhase() : switch (phase) {
            case -3 -> "essential-bound"; case -2 -> "essential-service/events:" + eventSlots;
            case -1 -> "material-bound"; case 0 -> "joint-value/events:" + eventSlots;
            default -> "release-refinement"; }; }
        @Override public boolean complete() { return result != null || expanded != null && expanded.complete(); }
        @Override public Optional<ProductionPortfolioChoice.Result> checkpoint() {
            // An essential-only candidate has not selected its expenditures.
            // Opted-in local consumers may also receive a labour-valid value
            // witness before value escalation and the optional date tie-break.
            var next = expanded == null ? Optional.<ProductionPortfolioChoice.Result>empty() : expanded.checkpoint();
            if (retainedWitness == null) return next;
            return next.filter(value -> value.commonWitness() && ProductionPortfolioChoice.compare(
                    value.alternatives().getFirst(), retainedWitness.alternatives().getFirst()) >= 0)
                    .or(() -> Optional.of(retainedWitness));
        }
        @Override public ProductionPortfolioChoice.Result result() {
            if (expanded != null) {
                var refined = expanded.result();
                // An expanded model's UNKNOWN cannot erase the best feasible
                // witness retained over exactly the same captured inputs.
                if (retainedWitness == null) return refined;
                return refined.commonWitness() && ProductionPortfolioChoice.compare(refined.alternatives().getFirst(),
                        retainedWitness.alternatives().getFirst()) >= 0 ? refined : retainedWitness;
            }
            if (result == null) throw new IllegalStateException("unfinished portfolio"); return result;
        }
        @Override public boolean advance() {
            if (complete()) return true;
            if (expanded != null) return expanded.advance();
            if (bounds.infeasible()) { infeasibleRelaxation = true; return finishWithoutWitness(CpSolverStatus.INFEASIBLE); }
            if (phase == -3) {
                var bound = new PortfolioCalculation(query, true, 1, upper, Bounds.NONE, solvers, false);
                bound.model.maximize(bound.essentialObjective);
                var solver = solvers.apply("portfolio-essential-bound");
                var status = run(solver, bound.model, "portfolio-essential-bound", id);
                if (status == CpSolverStatus.MODEL_INVALID) throw new IllegalArgumentException("invalid essential bound: " + bound.model.validate());
                var assessment = Bound.observed(status, solver, query, upper);
                bounds = new Bounds(assessment, bounds.monetary()); essentialUpper = assessment.ceiling();
                if (status == CpSolverStatus.INFEASIBLE) { infeasibleRelaxation = true; return finishWithoutWitness(status); }
                phase = -2; return false;
            }
            if (phase == -2) {
                model.maximize(essentialObjective);
                captureProblem(model, "household-essential/events:" + eventSlots, id, frames.getFirst().draft().labourEnvelope, .2 * scale);
                var solver = solvers.apply(nextPhase()); solver.getParameters().setMaxTimeInSeconds(.2 * scale);
                var status = run(solver, model, nextPhase(), id);
                if (refineLabour(solver, status)) return false;
                if (status == CpSolverStatus.MODEL_INVALID) throw new IllegalArgumentException("invalid essential service: " + model.validate());
                if (status == CpSolverStatus.FEASIBLE || status == CpSolverStatus.OPTIMAL) {
                    witness = solver;
                    model.addGreaterOrEqual(essentialObjective, solver.value(essentialObjective));
                    frames.getFirst().draft().hint(solver);
                    if (status == CpSolverStatus.FEASIBLE && scale < 10 && solver.bestObjectiveBound() > solver.objectiveValue()) {
                        scale = Math.min(10, scale * 4); return false;
                    }
                    essentialOptimal = status == CpSolverStatus.OPTIMAL && (frames.stream().allMatch(frame -> frame.draft().completeExpansion)
                            || solver.value(essentialObjective) >= essentialUpper);
                    phase = bounds.monetary() == null ? -1 : 0; scale = 1; return false;
                }
                if (status == CpSolverStatus.UNKNOWN && scale < 10) { scale = Math.min(10, scale * 4); return false; }
                if (witness != null) {
                    essentialOptimal = false; phase = bounds.monetary() == null ? -1 : 0; scale = 1; return false;
                }
                return finishWithoutWitness(status);
            }
            if (phase == -1) {
                var bound = new PortfolioCalculation(query, true, 1, upper, Bounds.NONE, solvers, false); bound.model.maximize(bound.objective);
                var solver = solvers.apply("portfolio-material-bound"); var status = run(solver, bound.model, "portfolio-material-bound", id);
                if (status == CpSolverStatus.MODEL_INVALID) throw new IllegalArgumentException("invalid portfolio bound: " + bound.model.validate());
                var assessment = Bound.observed(status, solver, query, upper);
                bounds = new Bounds(bounds.essential(), assessment); upper = Math.min(upper, assessment.ceiling());
                if (status == CpSolverStatus.INFEASIBLE) { infeasibleRelaxation = true; return finishWithoutWitness(status); }
                constrainUpperBound();
                phase = 0; return false;
            }
            LinearExpr economicObjective = objective;
            if (phase == 0) model.maximize(economicObjective);
            else {
                var dates = LinearExpr.newBuilder();
                frames.forEach(frame -> { frame.roots().forEach(root -> dates.add(root.ready())); frame.draft().works.forEach(work -> dates.add(work.end())); });
                model.minimize(dates);
            }
            // Capture the unrefined household objective, before adding the
            // solved incumbent's non-regression constraints. A frozen replay
            // can then distinguish costly food from physically impossible food.
            if (phase == 0) captureProblem(model, "household-value/events:" + eventSlots, id);
            var solver = solvers.apply(nextPhase()); solver.getParameters().setMaxTimeInSeconds(0.2 * scale);
            var status = run(solver, model, nextPhase(), id);
            if (refineLabour(solver, status)) return false;
            if (status == CpSolverStatus.MODEL_INVALID) throw new IllegalArgumentException("invalid portfolio: " + model.validate());
            if (status == CpSolverStatus.FEASIBLE || status == CpSolverStatus.OPTIMAL) {
                witness = solver;
                if (phase == 0) {
                    if (valueCheckpoints) retainCheckpoint(readCheckpoint(solver));
                    // FEASIBLE may still omit profitable, physically backed
                    // production. Refine value within the existing bounded
                    // allowance before switching to the optional date tie-break.
                    // Retain the full witness across cooperative yields.
                    model.addGreaterOrEqual(economicObjective, solver.value(economicObjective));
                    frames.getFirst().draft().hint(solver);
                    if (status == CpSolverStatus.FEASIBLE && scale < 10 && solver.bestObjectiveBound() > solver.objectiveValue()) {
                        scale = Math.min(10, scale * 4); return false;
                    }
                }
                if (phase == 0) {
                    optimal = essentialOptimal && status == CpSolverStatus.OPTIMAL && (frames.stream().allMatch(frame -> frame.draft().completeExpansion)
                            || solver.value(objective) >= upper);
                    if (frames.stream().allMatch(frame -> frame.draft().completeExpansion)) upper = solver.bestObjectiveBound();
                    // The date tie-break cannot erase attained service.
                    if (hasEssential) for (var frame : frames)
                        model.addGreaterOrEqual(frame.essential(), solver.value(frame.essential()));
                    phase = 2; scale = 1; return false;
                }
            } else if (phase == 0 && status == CpSolverStatus.UNKNOWN && scale < 10) {
                scale = Math.min(10, scale * 4); return false;
            }
            if (witness == null) {
                // No timeout turns an unexamined trip into a decision. Ordinary
                // domestic work retains its original valid witness.
                return finishWithoutWitness(status);
            }
            var evaluated = readEvaluations(witness);
            int selected = 0;
            optimal |= essentialOptimal && Math.subtractExact(Math.multiplyExact(evaluated.get(selected).score(), 2), selected) >= upper;
            var proven = new ProductionPortfolioChoice.Result(selected, evaluated, true, optimal,
                    Double.isFinite(upper) ? Optional.of(Math.floor((upper + 1) / 2)) : Optional.empty(), id);
            // A local programme also needs separate early and later releases.
            // One aggregate event cannot supply an urgent load and finish the
            // rest after its deadline. Refine the same physical programme,
            // retaining its useful witness, just as for a trade comparison.
            // Once every event is represented, more slots cannot close a
            // remaining solver gap and must not rebuild the identical model.
            if (!optimal && frames.stream().anyMatch(frame -> !frame.draft().completeExpansion)) {
                int retained = frames.stream().flatMap(frame -> frame.alternative().production().retainedEvents.values().stream())
                        .mapToInt(Integer::intValue).max().orElse(1);
                int next = Math.multiplyExact(Math.max(eventSlots, retained), 2);
                if (next <= MAX_BATCH_EVENTS) {
                    var alternatives = new ArrayList<ProductionPortfolioChoice.Alternative>();
                    for (int i = 0; i < frames.size(); i++) {
                        var old = frames.get(i).alternative();
                        alternatives.add(old.withIncumbent(evaluated.get(i).allocation()));
                    }
                    try {
                        expanded = new PortfolioCalculation(new ProductionPortfolioChoice.Query(alternatives, query.values()), false, next, upper, bounds, solvers, valueCheckpoints);
                        expanded.invocation = invocation;
                        retainCheckpoint(proven);
                        // The child now owns the suspended search. No old
                        // IntVar/expression may keep its ancestor model alive.
                        frames.clear(); witness = null; model = null; objective = null; essentialObjective = null;
                        return false;
                    } catch (ProductionPlanningIncomplete capacity) { /* Retain the useful bounded result as unknown. */ }
                }
            }
            result = proven;
            return true;
        }
    }
    private Map<String, ProductionPortfolioChoice.MaterialBalance> materials(CpSolver solver) {
        var totals = new TreeMap<String, long[]>();
        for (var source : sources) {
            long amount = solver.value(source.quantity());
            var item = totals.computeIfAbsent(source.item(), ignored -> new long[6]);
            int kind = source.process() != null ? 2 : source.purchased() ? 1 : 0;
            item[kind] = Math.addExact(item[kind], amount); item[5] = Math.addExact(item[5], amount);
        }
        for (var flow : flows) {
            long amount = solver.value(flow.quantity());
            var item = totals.get(flow.source().item());
            int kind = flow.need().root() ? 4 : 3;
            item[kind] = Math.addExact(item[kind], amount); item[5] = Math.subtractExact(item[5], amount);
        }
        var result = new TreeMap<String, ProductionPortfolioChoice.MaterialBalance>();
        totals.forEach((item, values) -> result.put(item, new ProductionPortfolioChoice.MaterialBalance(values[0], values[1], values[2], values[3], values[4], values[5])));
        return Map.copyOf(result);
    }
    private Outcome read(CpSolver solver, IntVar quantity, IntVar ready, Need root, boolean coverageOptimal, boolean costOptimal, String query) {
        return read(solver, quantity, ready, root, coverageOptimal, costOptimal, query, query);
    }
    private Outcome read(CpSolver solver, IntVar quantity, IntVar ready, Need root, boolean coverageOptimal, boolean costOptimal, String query, String invocation) {
        var produced = new TreeMap<String, Long>();
        var releases = new ArrayList<ProductionChainAllocation.Release>();
        var grouped = new TreeMap<String, ProductionChainAllocation.PlannedProcess>();
        var carry = new TreeMap<String, List<ProductionChainAllocation.Carry>>();
        var events = new TreeMap<String, Integer>();
        for (var work : works) {
            long batches = solver.value(work.added()); if (batches == 0) continue;
            var p = work.process(); var previous = grouped.get(p.id());
            events.merge(p.id(), Integer.parseInt(work.id().substring(work.id().lastIndexOf('#') + 1)) + 1, Math::max);
            var materials = new TreeMap<String, Long>(); var fuels = new TreeMap<String, Long>();
            if (previous != null) { materials.putAll(previous.inputs()); fuels.putAll(previous.fuels()); }
            p.inputs().forEach((item, count) -> materials.merge(item, Math.multiplyExact(batches, count), Math::addExact));
            work.fuels().forEach((item, value) -> { if (solver.value(value) > 0) fuels.merge(item, solver.value(value), Math::addExact); });
            var eventInputs = new TreeMap<String, Long>(); var eventFuels = new TreeMap<String, Long>();
            p.inputs().forEach((item, count) -> eventInputs.put(item, Math.multiplyExact(batches, count)));
            work.fuels().forEach((item, value) -> { if (solver.value(value) > 0) eventFuels.put(item, solver.value(value)); });
            releases.add(new ProductionChainAllocation.Release(p.id(), batches, solver.value(work.start()), solver.value(work.end()), eventInputs, eventFuels));
            long output = Math.multiplyExact(batches, p.outputPerBatch());
            produced.merge(p.product(), output, Math::addExact);
            grouped.put(p.id(), new ProductionChainAllocation.PlannedProcess(p.id(), p.product(), batches + (previous == null ? 0 : previous.batches()), materials, fuels));
            long spent = flows.stream().filter(flow -> work.id().equals(flow.source().process())).mapToLong(flow -> solver.value(flow.quantity())).sum();
            if (spent < output) carry.computeIfAbsent(p.product(), ignored -> new ArrayList<>()).add(new ProductionChainAllocation.Carry(work.id(), p.id(), output - spent, solver.value(work.end())));
        }
        carry.replaceAll((item, values) -> List.copyOf(values));
        long held = flows.stream().filter(f -> f.need() == root && f.source().existing()).mapToLong(f -> solver.value(f.quantity())).sum();
        return new Outcome(solver.value(quantity), held, solver.value(ready), produced, List.copyOf(grouped.values()), coverageOptimal, carry, events,
                basis.costing().isPresent()?solver.value(costs):0, releases, footprint(solver, query),
                basis.costing().map(ignored -> new ProductionChainAllocation.Expenditure(solver.value(inputExpense), solver.value(labourExpense),
                        solver.value(operatingExpense), solver.value(productiveTicks), costOptimal)), relaxed ? Optional.empty() : Optional.of(materialWitness(solver, invocation)));
    }
    private ProductionMaterialWitness materialWitness(CpSolver solver, String invocation) {
        var events = new ArrayList<ProductionMaterialWitness.Event>();
        for (var work : works) {
            long batches = solver.value(work.added()); if (batches == 0) continue;
            var local = basis.local().get(work.process().id()); var scope = Optional.ofNullable(local).map(ProductionChainAllocation.ProcessStock::scope);
            var heatScope = work.process().burnTicksPerBatch() > 0 ? Optional.of(scope.orElse(work.process().id())) : Optional.<String>empty();
            events.add(new ProductionMaterialWitness.Event(work.id(), work.process().id(), scope, heatScope, work.process().product(), batches,
                    Math.multiplyExact(batches, work.process().outputPerBatch()), Math.toIntExact(solver.value(ranks.get(work.id()))), solver.value(work.start()), solver.value(work.end())));
        }
        var sourceIds = new IdentityHashMap<Source, Integer>(); var needIds = new IdentityHashMap<Need, Integer>();
        var supplies = new ArrayList<ProductionMaterialWitness.Supply>(); var requirements = new ArrayList<ProductionMaterialWitness.Requirement>();
        var transfers = new ArrayList<ProductionMaterialWitness.Transfer>();
        java.util.function.Function<Source, Integer> captureSource = source -> {
                var origin = source.process() != null ? ProductionMaterialWitness.Origin.PRODUCTION
                        : source.localScope() != null ? source.fuelOnly() ? ProductionMaterialWitness.Origin.LOCAL_FUEL : ProductionMaterialWitness.Origin.LOCAL_INPUT
                        : source.existing() ? ProductionMaterialWitness.Origin.STOCK : source.purchased() ? ProductionMaterialWitness.Origin.PURCHASE : ProductionMaterialWitness.Origin.ARRIVAL;
                int id = supplies.size();
                supplies.add(new ProductionMaterialWitness.Supply(origin, source.item(), solver.value(source.quantity()), solver.value(source.date()),
                        Optional.ofNullable(source.process()), Optional.ofNullable(source.localScope()))); return id;
        };
        for (var flow : flows) {
            long quantity = solver.value(flow.quantity()); if (quantity == 0) continue;
            int sourceId = sourceIds.computeIfAbsent(flow.source(), captureSource);
            int needId = needIds.computeIfAbsent(flow.need(), need -> {
                int id = requirements.size();
                requirements.add(new ProductionMaterialWitness.Requirement(need.root() ? ProductionMaterialWitness.Use.CONSUMER
                        : need.fuel() ? ProductionMaterialWitness.Use.FUEL : ProductionMaterialWitness.Use.INPUT, need.item(), solver.value(need.quantity()),
                        solver.value(need.date()), Optional.ofNullable(need.process()), Optional.ofNullable(need.scope()))); return id;
            });
            transfers.add(new ProductionMaterialWitness.Transfer(sourceId, needId, quantity));
        }
        // Residual usable supply matters to other obligations even when this
        // witness did not consume it. Never derive that fact from JFR recording.
        for (var source : sources) if (source.localScope() == null && solver.value(source.quantity()) > 0) sourceIds.computeIfAbsent(source, captureSource);
        var heat = new ArrayList<ProductionMaterialWitness.HeatTransfer>();
        for (var flow : heatFlows) {
            long quantity = solver.value(flow.quantity()); if (quantity == 0) continue;
            heat.add(new ProductionMaterialWitness.HeatTransfer(Optional.ofNullable(flow.source().event()), flow.need().work().id(), flow.need().scope(),
                    solver.value(flow.source().quantity()), quantity, solver.value(flow.source().date()), solver.value(flow.need().work().start())));
        }
        return new ProductionMaterialWitness(invocation, events, supplies, requirements, transfers, heat);
    }
    private Optional<ProductionChainAllocation.Footprint> footprint(CpSolver solver, String query) {
        var event = new WitnessEvent();
        if (!event.isEnabled()) return Optional.empty();
        var stockDraw = new TreeMap<String, Long>(); var localDraw = new TreeMap<String, Long>();
        var unallocated = new TreeMap<String, Long>(); var spent = new IdentityHashMap<Source, Long>();
        for (var flow : flows) {
            long amount = solver.value(flow.quantity());
            if (amount == 0) continue;
            spent.merge(flow.source(), amount, Math::addExact);
            if (flow.source().existing()) stockDraw.merge(flow.source().item(), amount, Math::addExact);
            else if (flow.source().localScope() != null) localDraw.merge(flow.source().item(), amount, Math::addExact);
        }
        for (var source : sources) if (source.localScope() == null) {
            long remaining = solver.value(source.quantity()) - spent.getOrDefault(source, 0L);
            if (remaining > 0) unallocated.merge(source.item(), remaining, Math::addExact);
        }
        var workers = new TreeMap<String, Long>(); var processTicks = new TreeMap<String, Long>();
        workerAllocations.forEach((worker, uses) -> {
            long amount = uses.stream().mapToLong(solver::value).sum();
            if (amount > 0) workers.put(worker, amount);
        });
        for (var work : works) {
            long amount = solver.value(work.labour());
            if (amount > 0) processTicks.merge(work.process().id(), amount, Math::addExact);
        }
        event.query = query; event.stockKinds = stockDraw.size(); event.localKinds = localDraw.size(); event.workers = workers.size(); event.commit();
        return Optional.of(new ProductionChainAllocation.Footprint(stockDraw, localDraw, unallocated, workers, processTicks));
    }
}
