package io.farfrontier.palemirror.frontier.v3.model.supply;

import com.google.ortools.Loader;
import com.google.ortools.sat.*;
import java.util.*;

/** Pure finite material-flow optimization. No world reads, resource claims or executors.
 * A positive flow carries a causal date; cycles cannot manufacture their own inputs. */
final class CpSatProductionPlanning {
    record Outcome(long quantity, long existingStock, long requestReady, Map<String, Long> produced,
            List<ProductionChainAllocation.PlannedProcess> planned, boolean coverageOptimal) {
        static final Outcome EMPTY = new Outcome(0, 0, 0, Map.of(), List.of(), true);
        Outcome { produced = Map.copyOf(produced); planned = List.copyOf(planned); }
    }
    private static final class Native { static { Loader.loadNativeLibraries(); } static void load() { } }
    private record Source(String item, LinearArgument quantity, long maximum, LinearArgument date,
            String process, String localScope, boolean fuelOnly, boolean existing) { }
    private record Need(String item, LinearArgument quantity, long maximum, LinearArgument date,
            String process, String scope, boolean fuel, Set<String> allowed, boolean fresh, boolean root) { }
    private record Flow(Source source, Need need, IntVar quantity) { }
    private record Work(SupplyPlanner.Process process, IntVar count, IntVar added, IntVar start, IntVar end,
            IntVar labour, IntVar service, Map<String, IntVar> fuels) { }
    private final CpModel model = new CpModel();
    private final ProductionChainAllocation.Basis basis;
    private final List<SupplyPlanner.Process> processes;
    private final List<Source> sources = new ArrayList<>();
    private final List<Need> needs = new ArrayList<>();
    private final List<Flow> flows = new ArrayList<>();
    private final Map<Need, Long> heldByAcceptedRoot = new IdentityHashMap<>();
    private final List<Work> works = new ArrayList<>();
    private final LinearExprBuilder costs = LinearExpr.newBuilder();
    private final Map<String, List<IntVar>> heatUses = new HashMap<>();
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
            ProductionChainAllocation.Goal request, Map<String, List<SupplyPlanner.Arrival>> arrivals, Map<String, Long> reservations) {
        this.basis = basis; this.reservations = reservations;
        var roots = new ArrayList<>(goals); roots.add(request);
        var required = new HashSet<String>();
        for (var goal : roots) for (var p : basis.processes())
            if (p.product().equals(goal.item()) && goal.allowed().contains(p.id())) required.add(p.id());
        boolean changed;
        do {
            var inputs = new HashSet<String>();
            for (var p : basis.processes()) if (required.contains(p.id())) {
                inputs.addAll(p.inputs().keySet()); inputs.addAll(p.fuels().keySet());
            }
            changed = false;
            for (var p : basis.processes()) if (inputs.contains(p.product())) changed |= required.add(p.id());
        } while (changed);
        processes = basis.processes().stream().filter(p -> required.contains(p.id())).sorted(Comparator.comparing(SupplyPlanner.Process::id)).toList();
        long maximumDate = arrivals.values().stream().flatMap(List::stream).mapToLong(SupplyPlanner.Arrival::afterTicks).max().orElse(0);
        long totalDuration = processes.stream().mapToLong(p -> p.completionTicks(p.maximumBatches())).reduce(0, Math::addExact);
        long finite = Math.addExact(maximumDate, totalDuration);
        for (var g : goals) if (g.deadline() != Long.MAX_VALUE) finite = Math.max(finite, g.deadline());
        if (request.deadline() != Long.MAX_VALUE) finite = Math.max(finite, request.deadline());
        // When every obligation is dated, later work is irrelevant to this
        // solve. Do not give all time variables the sum of every maximum recipe
        // duration (potentially years) for a one-day production question.
        if (roots.stream().allMatch(goal -> goal.deadline() != Long.MAX_VALUE))
            finite = roots.stream().mapToLong(ProductionChainAllocation.Goal::deadline).max().orElse(0);
        horizon = Math.max(1, Math.min(finite, Long.MAX_VALUE / 1024));
        basis.stock().forEach((item, amount) -> {
            if (amount > 0) sources.add(new Source(item, model.newConstant(amount), amount, model.newConstant(0), null, null, false, true));
        });
        arrivals.forEach((item, lots) -> lots.forEach(lot -> {
            if (lot.afterTicks() <= horizon) sources.add(new Source(item, model.newConstant(lot.quantity()), lot.quantity(),
                    model.newConstant(lot.afterTicks()), null, null, false, false));
        }));
        var scopes = new TreeMap<String, ProductionChainAllocation.ProcessStock>();
        basis.local().values().forEach(value -> scopes.putIfAbsent(value.scope(), value));
        scopes.forEach((scope, value) -> {
            value.inputs().forEach((item, amount) -> addLocalSource(scope, item, amount, false));
            value.fuels().forEach((item, amount) -> addLocalSource(scope, item, amount, true));
            initialHeat.put(scope, value.heat());
        });
        for (var p : processes) addWork(p);
        constrainLabour(); constrainFinite(); constrainMachines();
        heatUses.forEach((scope, uses) -> model.addLessOrEqual(sum(uses), initialHeat.getOrDefault(scope, 0L)));
    }
    private void addLocalSource(String scope, String item, long amount, boolean fuel) {
        if (amount > 0) sources.add(new Source(item, model.newConstant(amount), amount, model.newConstant(0), null, scope, fuel, false));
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
    private void addWork(SupplyPlanner.Process p) {
        long prior = basis.used().getOrDefault(p.id(), 0L);
        if (prior > p.maximumBatches()) throw new IllegalArgumentException("used production exceeds capacity");
        long maximumRecipes = Math.max(prior, p.recipesAvailableBy(horizon));
        var count = model.newIntVar(prior, maximumRecipes, p.id()); counts.put(p.id(), count);
        var added = integer(maximumRecipes - prior, "new-recipes"); model.addEquality(added, LinearExpr.affine(count, 1, -prior));
        var on = model.newBoolVar("active:" + p.id());
        model.addGreaterOrEqual(added, 1).onlyEnforceIf(on); model.addEquality(added, 0).onlyEnforceIf(on.not());
        var start = integer(horizon, "start"); var end = integer(horizon, "end");
        ranks.put(p.id(), integer(processes.size(), "dependency-rank"));
        model.addEquality(start, 0).onlyEnforceIf(on.not()); model.addEquality(end, 0).onlyEnforceIf(on.not());
        var operations = operationCount(count, p);
        var totalService = integer(duration(p, p.maximumBatches()), "calendar");
        var nonempty = model.newBoolVar("nonempty:" + p.id());
        model.addGreaterOrEqual(count, 1).onlyEnforceIf(nonempty); model.addEquality(count, 0).onlyEnforceIf(nonempty.not());
        model.addEquality(totalService, LinearExpr.affine(operations, p.operationTicks(), p.firstOutputDelayTicks() - p.operationTicks())).onlyEnforceIf(nonempty);
        model.addEquality(totalService, 0).onlyEnforceIf(nonempty.not());
        var service = integer(duration(p, p.maximumBatches()) - duration(p, prior), "service");
        model.addEquality(service, LinearExpr.affine(totalService, 1, -duration(p, prior)));
        // Explicit source releases already include parallel field/ore work and
        // biological waiting. Reapplying a serial recipe duration would delay a
        // whole owner-confirmed harvest wave beyond its actual release.
        if (!p.releases().isEmpty() && p.inputs().isEmpty() && p.burnTicksPerBatch() == 0) model.addEquality(start, 0);
        else model.addGreaterOrEqual(end, sum(List.of(start, service))).onlyEnforceIf(on);
        if (p.releases().isEmpty()) model.addGreaterOrEqual(end, totalService).onlyEnforceIf(on);
        else {
            var curve = p.releases().stream().map(r -> new FiniteProductionCapacity.Limit(r.recipes(), r.afterTicks())).toList();
            model.addGreaterOrEqual(end, step(count, curve, "release")).onlyEnforceIf(on);
        }
        IntVar work;
        if (p.labourLimits().isEmpty()) work = scaled(operations, p.labourTicksPerOperation(), Math.ceilDiv(p.maximumBatches(), p.recipesPerOperation()), "labour-total");
        else work = step(count, p.labourLimits(), "labour-total");
        var labour = integer(p.labourTicks(p.maximumBatches()) - p.labourTicks(prior), "labour-new");
        model.addEquality(labour, LinearExpr.affine(work, 1, -p.labourTicks(prior)));
        costs.add(labour); costs.add(added); costs.add(end);
        var stock = basis.local().get(p.id()); String scope = stock == null ? null : stock.scope();
        if (scope != null) intervals.computeIfAbsent(scope, ignored -> new ArrayList<>()).add(
                model.newOptionalIntervalVar(start, service, end, on, "machine:" + p.id()));
        var output = scaled(added, p.outputPerBatch(), p.maximumBatches(), "output");
        sources.add(new Source(p.product(), output, Math.multiplyExact(p.maximumBatches(), p.outputPerBatch()), end, p.id(), null, false, false));
        p.inputs().forEach((item, quantity) -> needs.add(new Need(item, scaled(added, quantity, p.maximumBatches(), "input"),
                Math.multiplyExact(p.maximumBatches(), quantity), start, p.id(), scope, false, null, false, false)));
        var fuels = new TreeMap<String, IntVar>();
        if (p.burnTicksPerBatch() > 0) {
            String heatScope = scope == null ? p.id() : scope;
            long heat = scope == null ? basis.heat().getOrDefault(p.id(), 0L) : stock.heat();
            initialHeat.putIfAbsent(heatScope, heat);
            var initial = integer(heat, "initial-heat"); heatUses.computeIfAbsent(heatScope, ignored -> new ArrayList<>()).add(initial);
            var energy = LinearExpr.newBuilder().add(initial);
            // No free heat is claimed by inactive work.
            model.addLessOrEqual(initial, LinearExpr.term(on, heat));
            var fuelKinds = new ArrayList<Literal>();
            p.fuels().forEach((item, burn) -> {
                long maximum = Math.ceilDiv(Math.multiplyExact(p.maximumBatches(), p.burnTicksPerBatch()), burn);
                var fuel = integer(maximum, "fuel"); fuels.put(item, fuel); energy.addTerm(fuel, burn);
                if (scope != null) {
                    var kind = model.newBoolVar("fuel-kind:" + serial++); fuelKinds.add(kind);
                    model.addLessOrEqual(fuel, LinearExpr.term(kind, maximum));
                }
                model.addLessOrEqual(fuel, LinearExpr.term(on, maximum));
                needs.add(new Need(item, fuel, maximum, start, p.id(), scope, true, null, false, false));
            });
            if (!fuelKinds.isEmpty()) model.addAtMostOne(fuelKinds.toArray(Literal[]::new));
            model.addGreaterOrEqual(energy, LinearExpr.term(added, p.burnTicksPerBatch()));
        }
        works.add(new Work(p, count, added, start, end, labour, service, fuels));
    }
    private void constrainLabour() {
        var allocations = new HashMap<String, List<IntVar>>();
        var allProcesses = new HashMap<String, SupplyPlanner.Process>(); basis.processes().forEach(p -> allProcesses.put(p.id(), p));
        for (var p : basis.processes()) {
            var job = works.stream().filter(w -> w.process().id().equals(p.id())).findFirst();
            long reserved = p.labourTicks(reservations.getOrDefault(p.id(), 0L));
            if (p.labourCapacity().isEmpty() || job.isEmpty() && reserved == 0) continue;
            var crew = new ArrayList<IntVar>();
            p.labourCapacity().forEach((worker, declared) -> {
                long capacity = Math.min(declared, basis.labour().getOrDefault(worker, 0L));
                if (capacity > 0) {
                    var use = integer(capacity, "worker"); crew.add(use);
                    allocations.computeIfAbsent(worker, ignored -> new ArrayList<>()).add(use);
                }
            });
            model.addEquality(sum(crew), job.isPresent() ? LinearExpr.affine(job.orElseThrow().labour(), 1, reserved) : model.newConstant(reserved));
        }
        allocations.forEach((worker, values) -> model.addLessOrEqual(sum(values), basis.labour().getOrDefault(worker, 0L)));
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
            var required = used == null ? model.newConstant(finite.required(basis.used().getOrDefault(p.id(), 0L))) : step(used, finite.cumulative(), "finite-required");
            var assignment = new ArrayList<IntVar>();
            finite.available().forEach((pool, amount) -> {
                var use = integer(amount, "finite-use"); assignment.add(use); allocations.computeIfAbsent(pool, ignored -> new ArrayList<>()).add(use);
            });
            model.addEquality(sum(assignment), required);
        }
        allocations.forEach((pool, values) -> model.addLessOrEqual(sum(values), capacity.get(pool)));
    }
    private void constrainMachines() {
        var totals = new HashMap<String, LinearExprBuilder>(); var calendars = new HashMap<String, Long>();
        for (var p : basis.processes()) {
            var stock = basis.local().get(p.id()); if (stock == null) continue;
            calendars.put(stock.scope(), stock.operatingTicks());
            var total = totals.computeIfAbsent(stock.scope(), ignored -> LinearExpr.newBuilder());
            total.add(duration(p, basis.used().getOrDefault(p.id(), 0L)));
            works.stream().filter(w -> w.process().id().equals(p.id())).findFirst().ifPresent(w -> total.add(w.service()));
        }
        totals.forEach((scope, total) -> model.addLessOrEqual(total, calendars.get(scope)));
        intervals.values().forEach(values -> model.addNoOverlap(values.toArray(IntervalVar[]::new)));
    }
    private void connect() {
        var incoming = new IdentityHashMap<Need, List<IntVar>>(); var outgoing = new IdentityHashMap<Source, List<IntVar>>();
        long maximumPrice = Math.max(1, basis.prices().values().stream().filter(v -> v != Long.MAX_VALUE).mapToLong(Long::longValue).max().orElse(1));
        for (var need : needs) {
            for (var source : sources) {
                if (!source.item().equals(need.item()) || source.maximum() == 0 || source.process() != null && source.process().equals(need.process())) continue;
                if (source.localScope() != null && (!source.localScope().equals(need.scope()) || source.fuelOnly() != need.fuel())) continue;
                if (need.fresh() && source.process() == null) continue;
                if (need.allowed() != null && source.process() != null && !need.allowed().contains(source.process())) continue;
                var amount = integer(Math.min(need.maximum(), source.maximum()), "flow");
                var on = model.newBoolVar("flow-active:" + serial++);
                model.addGreaterOrEqual(amount, 1).onlyEnforceIf(on); model.addEquality(amount, 0).onlyEnforceIf(on.not());
                model.addLessOrEqual(source.date(), need.date()).onlyEnforceIf(on);
                if (source.process() != null && need.process() != null)
                    model.addLessThan(ranks.get(source.process()), ranks.get(need.process())).onlyEnforceIf(on);
                incoming.computeIfAbsent(need, ignored -> new ArrayList<>()).add(amount);
                outgoing.computeIfAbsent(source, ignored -> new ArrayList<>()).add(amount);
                flows.add(new Flow(source, need, amount));
                if (source.process() == null && !need.root()) {
                    long price = basis.prices().getOrDefault(source.item(), 0L);
                    // Objective units are normalized independently from exact physical constraints.
                    long coefficient = price == Long.MAX_VALUE ? 100_000 : Math.max(1, (long) (100_000.0 * price / maximumPrice));
                    costs.addTerm(amount, coefficient);
                }
            }
            model.addEquality(sum(incoming.getOrDefault(need, List.of())), need.quantity());
        }
        outgoing.forEach((source, values) -> model.addLessOrEqual(sum(values), source.quantity()));
        heldByAcceptedRoot.forEach((need, held) -> model.addEquality(sum(flows.stream()
                .filter(f -> f.need() == need && f.source().existing()).map(Flow::quantity).toList()), held));
    }
    @jdk.jfr.Name("io.farfrontier.palemirror.ProductionPlanSolve")
    @jdk.jfr.Label("Production plan optimization")
    @jdk.jfr.Category("Pale Mirror")
    static final class SolveEvent extends jdk.jfr.Event {
        String phase, status;
        int variables, constraints;
        long branches, conflicts;
        double objective, bound;
    }
    @jdk.jfr.Name("io.farfrontier.palemirror.ProductionPlanProblem")
    @jdk.jfr.Label("One incomplete production model")
    @jdk.jfr.Category("Pale Mirror")
    @jdk.jfr.Enabled(false)
    static final class ProblemEvent extends jdk.jfr.Event {
        String phase, protobufBase64;
        int variables, constraints;
    }
    private static final java.util.concurrent.atomic.AtomicBoolean problemCaptured = new java.util.concurrent.atomic.AtomicBoolean();
    private static CpSolverStatus run(CpSolver solver, CpModel model, String phase) {
        var event = new SolveEvent(); event.phase = phase;
        event.variables = model.getBuilder().getVariablesCount(); event.constraints = model.getBuilder().getConstraintsCount();
        event.begin();
        var status = solver.solve(model);
        event.status = status.name(); event.branches = solver.numBranches(); event.conflicts = solver.numConflicts();
        event.objective = solver.objectiveValue(); event.bound = solver.bestObjectiveBound(); event.commit();
        var problem = new ProblemEvent();
        if (!problem.isEnabled()) problemCaptured.set(false);
        else if (status == CpSolverStatus.UNKNOWN && problemCaptured.compareAndSet(false, true)) {
            byte[] bytes = model.getBuilder().build().toByteArray();
            if (bytes.length <= 2 * 1024 * 1024) {
                problem.phase = phase; problem.variables = event.variables; problem.constraints = event.constraints;
                problem.protobufBase64 = Base64.getEncoder().encodeToString(bytes); problem.commit();
                System.getLogger("io.farfrontier.palemirror.ProductionOptimization").log(System.Logger.Level.INFO,
                        "PMV3_PRODUCTION_MODEL_CAPTURED phase={0} variables={1} constraints={2}", phase, event.variables, event.constraints);
            }
        }
        return status;
    }
    private static CpSolver solver() {
        var solver = new CpSolver();
        // Captured native models spent the whole short slice in probing.
        // Keep normal presolve, but let bounded attempts reach actual search.
        solver.getParameters().setNumSearchWorkers(1).setMaxTimeInSeconds(0.2).setRandomSeed(1).setCpModelProbingLevel(0);
        return solver;
    }
    record JointOutcome(Outcome outcome, Map<String, Long> quantities) { }
    private record Root(ProductionChainAllocation.Goal goal, IntVar quantity, IntVar ready, Need need, int priority) { }
    static JointOutcome solveAll(ProductionChainAllocation.Basis basis, List<ProductionChainAllocation.Goal> accepted,
            List<ProductionChainAllocation.Request> requests, Map<String, List<SupplyPlanner.Arrival>> arrivals, Map<String, Long> reservations) {
        return optimize(basis, accepted, requests.stream().map(r -> new ProductionChainAllocation.Goal(r.item(), r.maximum(), r.deadline(), r.allowed(), false)).toList(),
                requests.stream().map(ProductionChainAllocation.Request::priority).toList(), arrivals, reservations);
    }
    static Outcome solve(ProductionChainAllocation.Basis basis, List<ProductionChainAllocation.Goal> accepted,
            ProductionChainAllocation.Goal request, Map<String, List<SupplyPlanner.Arrival>> arrivals, Map<String, Long> reservations) {
        return optimize(basis, accepted, List.of(request), List.of(0), arrivals, reservations).outcome();
    }
    private Root root(ProductionChainAllocation.Goal request, int priority, Map<String, List<SupplyPlanner.Arrival>> arrivals) {
        long possible = request.fresh() ? 0 : basis.stock().get(request.item());
        if (!request.fresh()) possible = Math.addExact(possible, arrivals.getOrDefault(request.item(), List.of()).stream().mapToLong(SupplyPlanner.Arrival::quantity).sum());
        for (var p : processes) if (p.product().equals(request.item()) && request.allowed().contains(p.id()))
            possible = Math.addExact(possible, Math.multiplyExact(p.maximumBatches(), p.outputPerBatch()));
        var quantity = integer(Math.min(request.quantity(), possible), "requested:" + request.item());
        var ready = integer(Math.min(request.deadline(), horizon), "requested-ready");
        var need = new Need(request.item(), quantity, Math.min(request.quantity(), possible), ready, null, null, false, request.allowed(), request.fresh(), true);
        needs.add(need); return new Root(request, quantity, ready, need, priority);
    }
    record Query(ProductionChainAllocation.Basis basis, List<ProductionChainAllocation.Goal> accepted,
            List<ProductionChainAllocation.Goal> requests, List<Integer> priorities,
            Map<String, List<SupplyPlanner.Arrival>> arrivals, Map<String, Long> reservations) {
        Query {
            accepted = List.copyOf(accepted); requests = List.copyOf(requests); priorities = List.copyOf(priorities);
            var copied = new TreeMap<String, List<SupplyPlanner.Arrival>>();
            arrivals.forEach((item, values) -> copied.put(item, List.copyOf(values)));
            arrivals = Map.copyOf(copied); reservations = Map.copyOf(reservations);
        }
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
        var query = new Query(basis, accepted, requests, priorities, arrivals, reservations);
        return ProductionPlanningContinuation.evaluate(query, () -> new Calculation(query, solvers));
    }
    /** One retained optimizer, never shared between independent invocations.
     * Completing a phase returns to Pekko before the next native solve. */
    static final class Calculation {
        private CpSatProductionPlanning draft;
        private CpSolver witness;
        private final java.util.function.Function<String, CpSolver> solvers;
        private final List<Root> roots;
        private final List<Integer> priorities;
        private int phase;
        private boolean coverageOptimal = true;
        private JointOutcome result;
        private ProductionPlanningIncomplete incomplete;
        Calculation(Query query, java.util.function.Function<String, CpSolver> solvers) {
            Native.load(); this.solvers = solvers;
            var all = new ArrayList<>(query.accepted()); all.addAll(query.requests());
            draft = new CpSatProductionPlanning(query.basis(), all, query.requests().getFirst(), query.arrivals(), query.reservations());
            for (var goal : query.accepted()) {
                var need = new Need(goal.item(), draft.model.newConstant(goal.quantity()), goal.quantity(),
                        draft.model.newConstant(Math.min(goal.deadline(), draft.horizon)), null, null, false, goal.allowed(), goal.fresh(), true);
                draft.needs.add(need);
                if (goal.held() >= 0) draft.heldByAcceptedRoot.put(need, goal.held());
            }
            roots = new ArrayList<>();
            for (int i = 0; i < query.requests().size(); i++) roots.add(draft.root(query.requests().get(i), query.priorities().get(i), query.arrivals()));
            priorities = List.copyOf(new TreeSet<>(query.priorities()));
            draft.connect();
        }
        String nextPhase() { return phase < priorities.size() ? "priority:" + priorities.get(phase) : "cost-refinement"; }
        boolean complete() { return result != null || incomplete != null; }
        JointOutcome result() {
            if (incomplete != null) throw incomplete;
            if (result == null) throw new IllegalStateException("production calculation unfinished");
            return result;
        }
        boolean advance() {
            if (complete()) return true;
            if (phase < priorities.size()) {
                int priority = priorities.get(phase++);
                var objective = LinearExpr.newBuilder();
                roots.stream().filter(r -> r.priority() == priority).forEach(root -> objective.addTerm(root.quantity(),
                        Math.max(1, 1_000_000L / Math.max(1, root.goal().quantity()))));
                draft.model.maximize(objective);
                var candidate = solvers.apply("priority:" + priority); var status = run(candidate, draft.model, "priority:" + priority);
                if (status == CpSolverStatus.MODEL_INVALID) throw new IllegalArgumentException("invalid production model: " + draft.model.validate());
                if (status == CpSolverStatus.INFEASIBLE) throw new IllegalStateException("accepted hypothetical production became infeasible");
                if (status == CpSolverStatus.UNKNOWN || status == CpSolverStatus.FEASIBLE && candidate.value(objective) == 0) {
                    if (witness == null) {
                        incomplete = new ProductionPlanningIncomplete("production search has no useful required-priority witness yet");
                        draft = null; roots.clear();
                        return true;
                    }
                    coverageOptimal = false; phase = priorities.size();
                } else {
                    coverageOptimal &= status == CpSolverStatus.OPTIMAL;
                    witness = candidate;
                    draft.model.addEquality(objective, candidate.value(objective));
                    draft.hint(candidate);
                }
                return false;
            }
            roots.forEach(r -> draft.costs.add(r.ready()));
            draft.model.minimize(draft.costs);
            var refined = solvers.apply("cost-refinement"); var status = run(refined, draft.model, "cost-refinement");
            if (status == CpSolverStatus.OPTIMAL || status == CpSolverStatus.FEASIBLE) witness = refined;
            var quantities = new TreeMap<String, Long>();
            for (var root : roots) quantities.put(root.goal().item(), witness.value(root.quantity()));
            var first = roots.getFirst();
            result = new JointOutcome(draft.read(witness, first.quantity(), first.ready(), first.need(), coverageOptimal), Map.copyOf(quantities));
            draft = null; witness = null; roots.clear();
            return true;
        }
    }
    private void hint(CpSolver solver) {
        model.getBuilder().clearSolutionHint();
        for (int i = 0; i < model.getBuilder().getVariablesCount(); i++) {
            var variable = model.getIntVarFromProtoIndex(i); model.addHint(variable, solver.value(variable));
        }
    }
    private Outcome read(CpSolver solver, IntVar quantity, IntVar ready, Need root, boolean coverageOptimal) {
        var produced = new TreeMap<String, Long>(); var planned = new ArrayList<ProductionChainAllocation.PlannedProcess>();
        for (var work : works) {
            long batches = solver.value(work.added()); if (batches == 0) continue;
            var p = work.process(); var materials = new TreeMap<String, Long>(); var fuels = new TreeMap<String, Long>();
            p.inputs().forEach((item, count) -> materials.put(item, Math.multiplyExact(batches, count)));
            work.fuels().forEach((item, value) -> { if (solver.value(value) > 0) fuels.put(item, solver.value(value)); });
            produced.merge(p.product(), Math.multiplyExact(batches, p.outputPerBatch()), Math::addExact);
            planned.add(new ProductionChainAllocation.PlannedProcess(p.id(), p.product(), batches, materials, fuels));
        }
        long held = flows.stream().filter(f -> f.need() == root && f.source().existing()).mapToLong(f -> solver.value(f.quantity())).sum();
        return new Outcome(solver.value(quantity), held, solver.value(ready), produced, planned, coverageOptimal);
    }
}
