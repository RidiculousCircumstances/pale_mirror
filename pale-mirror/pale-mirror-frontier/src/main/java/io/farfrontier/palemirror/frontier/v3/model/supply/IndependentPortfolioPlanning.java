package io.farfrontier.palemirror.frontier.v3.model.supply;

import static io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.*;
import static io.farfrontier.palemirror.frontier.v3.model.supply.BatchProductionSchedule.*;

import java.util.*;

/** Detached agenda search. The legacy recursive producer search is disabled in every
 * schedule created here. A failed insertion supplies a dated, scoped dependency;
 * the agenda chooses its producer, quantity and mode and retries from the unchanged
 * parent. Accepted work is processed before optional consumer roots. */
final class IndependentPortfolioPlanning implements ProductionPlanningContinuation.PortfolioCalculation {
    private enum Class { HARD, EARLY, FREE }
    private record Root(int index, Class kind, Goal goal, int priority) {}
    private sealed interface Action permits Consume, Produce {
        boolean insert(BatchProductionSchedule schedule);
        boolean protectedWork();
    }
    private record Consume(Root root, long quantity) implements Action {
        public boolean insert(BatchProductionSchedule schedule) { return schedule.root(root.goal(), quantity); }
        public boolean protectedWork() { return root.goal().purpose() == Purpose.PROTECTED; }
    }
    private record Produce(SupplyPlanner.Process process, long batches, long deadline, Mode mode,
                           boolean protectedWork) implements Action {
        public boolean insert(BatchProductionSchedule schedule) {
            schedule.mode = mode;
            schedule.protect = protectedWork;
            return schedule.produce(process, batches, deadline, Set.of(process.product()));
        }
    }
    private static final class Probe {
        int steps;
    }
    private record Node(BatchProductionSchedule schedule, List<ProductionPurchaseOptions.Choice> purchases,
                        List<Action> agenda, List<Action> history, Set<Integer> closed,
                        Map<String, Long> quantities, Map<String, Long> near, Probe probe) {
        Node withAgenda(List<Action> next) {
            return new Node(schedule, purchases, next, history, closed, quantities, near, agenda.isEmpty() ? new Probe() : probe);
        }
        Node skip(int root) {
            var done = new HashSet<>(closed); done.add(root);
            return new Node(schedule, purchases, agenda, history, Set.copyOf(done), quantities, near, probe);
        }
        Node accepted(BatchProductionSchedule next, Action action) {
            var actions = new ArrayList<>(history); actions.add(action);
            var done = new HashSet<>(closed);
            var counts = new TreeMap<>(quantities);
            var early = new TreeMap<>(near);
            if (action instanceof Consume consume) {
                var root = consume.root();
                if (root.kind() != Class.HARD) counts.merge(root.goal().item(), consume.quantity(), Math::addExact);
                if (root.kind() == Class.EARLY) early.merge(root.goal().item(), consume.quantity(), Math::addExact);
                if (root.kind() == Class.HARD || counts.getOrDefault(root.goal().item(), 0L) >= root.goal().quantity())
                    done.add(root.index());
            }
            return new Node(next, purchases, List.copyOf(agenda.subList(1, agenda.size())), List.copyOf(actions),
                    Set.copyOf(done), Map.copyOf(counts), Map.copyOf(early), probe);
        }
    }

    record Review(int alternative, int advances, long work, long validationWork, int checked,
                  int open, int peakOpen, int discarded, int blocked, String stop, boolean complete, Optional<Proof> proof) {}
    record Proof(List<WorkerSpan> workers, List<ToolSpan> tools, List<HaulSpan> hauls) {}
    private static final class Validation {
        final Node candidate;
        final ProductionPortfolioChoice.Evaluation proposed;
        BatchProductionSchedule replay;
        int cursor;
        Validation(Node candidate, ProductionPortfolioChoice.Evaluation proposed) {
            this.candidate = candidate; this.proposed = proposed;
        }
    }
    private final ProductionPortfolioChoice.Query query;
    private final int insertionLimit, width, maxAdvances, maxOpen;
    private final long maxWork;
    private final boolean traceAssignments;
    private final String invocation = UUID.randomUUID().toString();
    private final ArrayDeque<Node> open = new ArrayDeque<>();
    private final List<ProductionPortfolioChoice.Evaluation> evaluated = new ArrayList<>();
    private final List<Proof> proofs = new ArrayList<>();
    private ProductionPortfolioChoice.Evaluation best;
    private List<Root> roots = List.of();
    private PortfolioProblem problem;
    private ProductionPortfolioChoice.Alternative alternative;
    private ProductionPortfolioChoice.Result result;
    private Validation validation;
    private Proof selectedProof;
    private int advances, checked, dropped, blocked, peakOpen, remainingAtStop;
    private long work, validationWork;
    private boolean limited;
    private String stop = "RUNNING";

    IndependentPortfolioPlanning(ProductionPortfolioChoice.Query query, int insertionLimit, int width, int maxAdvances, long maxWork) {
        this(query, insertionLimit, width, maxAdvances, maxWork, false);
    }

    IndependentPortfolioPlanning(ProductionPortfolioChoice.Query query, int insertionLimit, int width, int maxAdvances, long maxWork, boolean traceAssignments) {
        if (insertionLimit < 1 || insertionLimit > BatchProductionPlanning.WORK_LIMIT || width < 1 || width > 32
                || maxAdvances < 1 || maxWork < 1) throw new IllegalArgumentException("invalid independent search limits");
        this.query = query; this.insertionLimit = insertionLimit; this.width = width;
        this.maxAdvances = maxAdvances; this.maxWork = maxWork;
        this.traceAssignments = traceAssignments;
        maxOpen = 32 * width;
    }

    @Override public boolean complete() { return result != null; }
    @Override public String nextPhase() {
        if (complete()) return stop;
        if (validation != null) return "VALIDATE:" + validation.cursor + "/" + validation.candidate.history().size();
        return "AGENDA:" + evaluated.size() + "/" + advances + "/" + open.size();
    }
    @Override public ProductionPortfolioChoice.Result result() { return Objects.requireNonNull(result); }
    @Override public Optional<ProductionPortfolioChoice.Result> checkpoint() {
        if (query.alternatives().size() != 1 || best == null || !best.feasible()) return Optional.empty();
        return Optional.of(new ProductionPortfolioChoice.Result(0, List.of(best), true,
                ProductionPortfolioChoice.Assessment.WORK_LIMIT, invocation));
    }
    Review review() { return new Review(evaluated.size(), advances, work, validationWork, checked,
            complete() ? remainingAtStop : open.size() + (validation == null ? 0 : 1), peakOpen, dropped, blocked, stop, complete(), Optional.ofNullable(selectedProof)); }
    void discard() { open.clear(); validation = null; }

    @Override public boolean advance() {
        if (complete()) return true;
        if (alternative == null) {
            if (advances >= maxAdvances || work >= maxWork) return finish("BUDGET");
            startAlternative(query.alternatives().get(evaluated.size()));
            advances++;
            return false;
        }
        if (advances >= maxAdvances || work + validationWork >= maxWork) return finish("BUDGET");
        if (validation != null) {
            advances++;
            validateStep();
            return false;
        }
        if (open.isEmpty()) {
            evaluated.add(best);
            proofs.add(selectedProof);
            alternative = null;
            best = null;
            selectedProof = null;
            if (evaluated.size() == query.alternatives().size()) return finish("FRONTIER_EMPTY");
            return false;
        }
        advances++;
        var node = open.removeFirst();
        if (!node.agenda().isEmpty()) insert(node);
        else expand(node);
        return false;
    }

    private boolean finish(String reason) {
        if (reason.equals("BUDGET")) limited = true;
        if (alternative != null) { evaluated.add(best); proofs.add(selectedProof); }
        while (evaluated.size() < query.alternatives().size()) {
            var a = query.alternatives().get(evaluated.size());
            evaluated.add(ProductionPortfolioChoice.Evaluation.unavailable(ProductionPortfolioChoice.Feasibility.UNKNOWN, a.essentialServices()));
            proofs.add(null);
        }
        int selected = 0;
        for (int i = 1; i < evaluated.size(); i++)
            if (ProductionPortfolioChoice.compare(evaluated.get(i), evaluated.get(selected)) > 0) selected = i;
        boolean feasible = evaluated.get(selected).feasible();
        selectedProof = proofs.get(selected);
        stop = reason;
        result = new ProductionPortfolioChoice.Result(selected, evaluated, feasible,
                limited ? ProductionPortfolioChoice.Assessment.WORK_LIMIT : feasible
                ? ProductionPortfolioChoice.Assessment.CHECKED_OPTIONS : ProductionPortfolioChoice.Assessment.NO_WITNESS, invocation);
        remainingAtStop = open.size() + (validation == null ? 0 : 1);
        discard();
        return true;
    }

    private void startAlternative(ProductionPortfolioChoice.Alternative a) {
        alternative = a;
        problem = a.production();
        best = ProductionPortfolioChoice.Evaluation.unavailable(ProductionPortfolioChoice.Feasibility.UNKNOWN, a.essentialServices());
        var list = new ArrayList<Root>();
        for (var goal : problem.accepted) list.add(new Root(list.size(), Class.HARD, goal.protect(), 0));
        var services = new HashSet<String>();
        a.serviceDemands().forEach(demand -> services.addAll(demand.optionLimits().keySet()));
        for (var request : problem.requests) {
            var target = a.earlyServices().get(request.item());
            if (target == null) continue;
            long count = Math.min(request.maximum(), Math.max(0, target.quantity()
                    - a.earlyCredits().getOrDefault(request.item(), 0L) - problem.fixedConsumer.getOrDefault(request.item(), 0L)));
            if (count > 0) list.add(new Root(list.size(), Class.EARLY, new Goal(request.item(), count,
                    Math.min(request.deadline(), target.withinTicks()), request.allowed(), false, List.of(), Purpose.PROTECTED), request.priority()));
        }
        for (var request : problem.requests) list.add(new Root(list.size(), Class.FREE,
                new Goal(request.item(), request.maximum(), request.deadline(), request.allowed(), false, List.of(),
                        services.contains(request.item()) ? Purpose.EQUIPMENT_SERVICE : Purpose.OUTPUT), request.priority()));
        roots = List.copyOf(list);
        // Purchases are explicit competing alternatives, including partial lots and
        // independently valid combinations. The captured cash/group validator is authoritative.
        var purchases = purchaseVariants(problem.purchaseOptions);
        if (problem.incumbentFeasible && !problem.incumbent.purchases().isEmpty() && !purchases.contains(problem.incumbent.purchases())) {
            problem.purchaseOptions.validate(problem.incumbent.purchases());
            purchases.add(problem.incumbent.purchases());
        }
        for (var chosen : purchases) {
            var budget = budget();
            try {
                var schedule = new BatchProductionSchedule(physical(chosen), problem.arrivals, problem.reservations, budget, 0, true, traceAssignments);
                var empty = new Node(schedule, chosen, List.of(), List.of(), Set.of(), Map.of(), problem.fixedConsumer, new Probe());
                open.addLast(empty);
                if (problem.incumbentFeasible && chosen.equals(problem.incumbent.purchases()) && !problem.incumbent.next().releases().isEmpty()) {
                    var retained = incumbentAgenda(schedule);
                    if (!retained.isEmpty()) open.addFirst(empty.withAgenda(retained));
                }
            } catch (BatchProductionPlanning.Limit | ProductionPlanningIncomplete unavailable) {
                limited = true;
            } finally { work += insertionLimit - budget.remaining; }
        }
        peakOpen = Math.max(peakOpen, open.size());
    }

    private List<Action> incumbentAgenda(BatchProductionSchedule schedule) {
        // A previous programme is a captured proposal, not proof that it can
        // still be placed. Try its explicit operation order on the same new
        // calendars; if any obligation fails, its remaining stock is discarded.
        var agenda = new ArrayList<Action>();
        for (var release : problem.incumbent.next().releases()) {
            var process = schedule.basis.processes().stream().filter(p -> p.id().equals(release.process())).findFirst().orElse(null);
            if (process == null) return List.of();
            String fuel = release.fuels().size() == 1 ? release.fuels().keySet().iterator().next() : "";
            agenda.add(new Produce(process, release.batches(), release.releasedAt(), new Mode(process.id(), fuel, "", ""), false));
        }
        var early = new TreeMap<String, Long>();
        for (var root : roots) {
            long fixed = problem.fixedConsumer.getOrDefault(root.goal().item(), 0L);
            long amount = switch (root.kind()) {
                case HARD -> root.goal().quantity();
                case EARLY -> Math.min(root.goal().quantity(), Math.max(0, problem.incumbent.nearTerm().getOrDefault(root.goal().item(), 0L) - fixed));
                case FREE -> Math.min(root.goal().quantity(), Math.max(0, problem.incumbent.quantities().getOrDefault(root.goal().item(), 0L) - fixed - early.getOrDefault(root.goal().item(), 0L)));
            };
            if (root.kind() == Class.EARLY) early.put(root.goal().item(), amount);
            if (amount > 0) agenda.add(new Consume(root, amount));
        }
        return List.copyOf(agenda);
    }

    private Basis physical(List<ProductionPurchaseOptions.Choice> purchases) {
        var b = problem.basis;
        var bought = new TreeMap<>(b.purchases());
        ProductionPurchaseOptions.arrivals(purchases).forEach((item, lots) -> {
            var all = new ArrayList<>(bought.getOrDefault(item, List.of())); all.addAll(lots); bought.put(item, List.copyOf(all));
        });
        return new Basis(b.processes(), b.stock(), b.used(), b.labour(), b.heat(), b.prices(), b.local(), b.absences(),
                b.costing(), bought, b.serviceCaps(), b.labourCalendar(), b.haul());
    }

    private List<List<ProductionPurchaseOptions.Choice>> purchaseVariants(ProductionPurchaseOptions options) {
        var variants = new ArrayList<List<ProductionPurchaseOptions.Choice>>(); variants.add(List.of());
        for (var lot : options.lots()) {
            var previous = List.copyOf(variants);
            for (int tariff = 0; tariff < lot.offer().transport().options().size(); tariff++) {
                long max = Math.min(lot.offer().quantity(), lot.offer().transport().options().get(tariff).capacity());
                for (long quantity : lot.exactQuantity() ? List.of(lot.offer().quantity()) : quantities(max, 1)) {
                    if (quantity < 1 || quantity > max) continue;
                    var choice = new ProductionPurchaseOptions.Choice(lot, quantity, tariff);
                    for (var prefix : previous) {
                        var next = new ArrayList<>(prefix); next.add(choice);
                        try { options.validate(next); }
                        catch (IllegalArgumentException rejected) { continue; }
                        if (variants.size() >= maxOpen) { limited = true; dropped++; return variants; }
                        variants.add(List.copyOf(next));
                    }
                }
            }
        }
        return variants;
    }

    private BatchProductionPlanning.Budget budget() { return new BatchProductionPlanning.Budget(insertionLimit); }

    private void push(List<Node> nodes) {
        // Earlier items are the simple deterministic branch. Other feasible resource
        // remainders remain available to resume without rebuilding the prefix.
        int retain = Math.min(nodes.size(), Math.max(0, maxOpen - open.size()));
        if (retain < nodes.size()) { limited = true; dropped += nodes.size() - retain; }
        for (int i = retain - 1; i >= 0; i--) open.addFirst(nodes.get(i));
        peakOpen = Math.max(peakOpen, open.size());
    }

    private void expand(Node node) {
        for (var root : roots) if (root.kind() == Class.HARD && !node.closed().contains(root.index())) {
            push(List.of(node.withAgenda(List.of(new Consume(root, root.goal().quantity())))));
            return;
        }
        for (var minimum : problem.productionMinima) {
            long done = node.schedule().events.stream().mapToLong(event -> event.batches() * minimum.processes().getOrDefault(event.process(), 0L)).sum();
            if (done >= minimum.quantity()) continue;
            var choices = new ArrayList<Node>();
            long deadline = roots.stream().mapToLong(r -> r.goal().deadline()).max().orElse(Long.MAX_VALUE);
            for (var process : node.schedule().basis.processes()) {
                long coefficient = minimum.processes().getOrDefault(process.id(), 0L);
                if (coefficient == 0) continue;
                long count = Math.min(Math.ceilDiv(minimum.quantity() - done, coefficient),
                        process.recipesAvailableBy(deadline) - node.schedule().used.getOrDefault(process.id(), 0L));
                if (count > 0) for (var mode : modes(process, node.schedule()))
                    choices.add(node.withAgenda(List.of(new Produce(process, count, deadline, mode, true))));
            }
            push(choices);
            return;
        }
        consider(node);
        var remaining = roots.stream().filter(root -> !node.closed().contains(root.index())).sorted(
                Comparator.comparing(Root::kind).thenComparingInt(Root::priority)
                        .thenComparingLong(root -> root.goal().deadline()).thenComparingInt(Root::index)).toList();
        if (remaining.isEmpty()) return;
        var choices = new ArrayList<Node>();
        Class kind = remaining.getFirst().kind();
        int rootChoices = 0;
        for (var root : remaining) {
            if (root.kind() != kind || rootChoices++ >= width) break;
            long maximum = Math.max(0, root.goal().quantity() - node.quantities().getOrDefault(root.goal().item(), 0L));
            long upper = root.goal().purpose() == Purpose.EQUIPMENT_SERVICE ? maximum : upper(node.schedule(), root.goal(), maximum);
            long unit = node.schedule().basis.processes().stream().filter(p -> root.goal().allowed().contains(p.id()))
                    .mapToLong(SupplyPlanner.Process::outputPerBatch).min().orElse(1);
            // A zero option is always legal for a free root. We keep smaller whole
            // batches as competing remainders instead of committing all stock to it.
            for (long amount : rootQuantities(upper, unit))
                choices.add(node.withAgenda(List.of(new Consume(root, amount))));
            choices.add(node.skip(root.index()));
        }
        if (remaining.stream().filter(r -> r.kind() == kind).count() > width) limited = true;
        push(choices);
    }

    private long upper(BatchProductionSchedule s, Goal goal, long maximum) {
        long amount = s.available(goal.item(), goal.deadline());
        for (var process : s.basis.processes()) if (process.product().equals(goal.item()) && goal.allowed().contains(process.id())) {
            long count = Math.max(0, process.recipesAvailableBy(goal.deadline()) - s.used.getOrDefault(process.id(), 0L));
            try { amount = Math.addExact(amount, Math.multiplyExact(count, process.outputPerBatch())); }
            catch (ArithmeticException overflow) { return maximum; }
        }
        return Math.min(maximum, amount);
    }

    private List<Long> quantities(long max, long unit) {
        if (max <= 0) return List.of();
        var result = new LinkedHashSet<Long>();
        if (max <= 8) for (long count = max; count > 0; count--) result.add(count);
        else {
            result.add(max); result.add(Math.min(max, unit));
            for (long count = max / 2; count > unit; count /= 2) result.add(Math.max(unit, count - count % unit));
            result.add(1L);
            if (result.size() < max) limited = true;
        }
        return List.copyOf(result);
    }

    private List<Long> rootQuantities(long max, long unit) {
        if (max <= 0) return List.of();
        var result = new LinkedHashSet<Long>();
        result.add(Math.min(max, Math.max(unit, 4)));
        result.add(Math.min(max, unit));
        result.addAll(quantities(max, unit));
        return List.copyOf(result);
    }

    private List<Mode> modes(SupplyPlanner.Process process, BatchProductionSchedule schedule) {
        var result = new LinkedHashSet<Mode>(); result.add(Mode.DEFAULT);
        for (String fuel : new TreeSet<>(process.fuels().keySet())) result.add(new Mode(process.id(), fuel, "", ""));
        if (width > 1) {
            process.labourCapacity().keySet().stream().sorted(Comparator.comparingLong(worker -> schedule.workerAt.getOrDefault(worker, 0L)))
                    .limit(Math.min(2, width)).forEach(worker -> result.add(new Mode(process.id(), "", worker, "")));
            if (schedule.basis.haul().isPresent() && schedule.basis.local().containsKey(process.id()))
                schedule.basis.haul().get().couriers().keySet().stream().limit(Math.min(2, width))
                        .forEach(courier -> result.add(new Mode(process.id(), "", "", courier)));
        }
        return List.copyOf(result);
    }

    private void insert(Node node) {
        // A difficult quantity must not monopolise all other roots or modes.
        // The common probe counter also charges the private prerequisite siblings.
        if (++node.probe().steps > width * 48) { limited = true; dropped++; return; }
        var action = node.agenda().getFirst();
        var budget = budget();
        try {
            var trial = new BatchProductionSchedule(node.schedule(), budget);
            trial.resetConflictHints(); trial.mode = Mode.DEFAULT; trial.protect = action.protectedWork();
            if (action.insert(trial)) {
                push(List.of(node.accepted(trial, action)));
                return;
            }
            blocked++;
            var children = new ArrayList<Node>();
            if (node.agenda().size() >= 64) { limited = true; return; }
            for (var shortage : trial.shortfalls) {
                // The shortage is from a failed copy. No draws, work or rights
                // from that copy survive. The prerequisite is inserted explicitly.
                long needed = shortage.quantity();
                var producers = node.schedule().basis.processes().stream().filter(process -> process.product().equals(shortage.item())
                        && (shortage.allowed() == null || shortage.allowed().contains(process.id())))
                        .filter(process -> node.agenda().stream().noneMatch(task -> task instanceof Produce pending && pending.process().id().equals(process.id())))
                        .sorted(Comparator.comparingLong((SupplyPlanner.Process p) -> p.completionTicks(1)).thenComparing(SupplyPlanner.Process::id)).toList();
                var byProducer = new ArrayList<List<Node>>();
                for (var process : producers) {
                    long max = Math.min(Math.ceilDiv(needed, process.outputPerBatch()), process.recipesAvailableBy(shortage.deadline())
                            - node.schedule().used.getOrDefault(process.id(), 0L));
                    var alternatives = new ArrayList<Node>();
                    alternativesLoop:
                    for (var mode : modes(process, node.schedule()))
                        for (long count : quantities(max, process.recipesPerOperation())) {
                            var agenda = new ArrayList<Action>();
                            agenda.add(new Produce(process, count, shortage.deadline(), mode, action.protectedWork()));
                            agenda.addAll(node.agenda());
                            alternatives.add(node.withAgenda(List.copyOf(agenda)));
                            if (alternatives.size() >= width * 2) {
                                limited = true;
                                break alternativesLoop;
                            }
                        }
                    if (!alternatives.isEmpty()) byProducer.add(alternatives);
                }
                // First give distinct physical producers a chance. A large mode
                // family at one station cannot hide every other station.
                for (int rank = 0; rank < width * 2 && children.size() < maxOpen; rank++) {
                    for (var alternatives : byProducer) if (rank < alternatives.size()) {
                        children.add(alternatives.get(rank));
                        if (children.size() == maxOpen) { limited = true; break; }
                    }
                }
                if (children.size() == maxOpen) break;
            }
            push(children);
        } catch (BatchProductionPlanning.Limit | ProductionPlanningIncomplete incomplete) {
            limited = true;
        } finally { work += insertionLimit - budget.remaining; }
    }

    private ProductionPortfolioChoice.Evaluation evaluate(Node node, BatchProductionSchedule schedule) {
        boolean full = problem.requests.stream().allMatch(r -> node.quantities().getOrDefault(r.item(), 0L) >= r.maximum());
        var first = roots.isEmpty() ? new Goal(schedule.basis.stock().keySet().stream().sorted().findFirst().orElseThrow(), 0, 0, Set.of(), false) : roots.getFirst().goal();
        var outcome = schedule.result(first, node.quantities(), full, invocation, true, (int)Math.min(Integer.MAX_VALUE, work));
        var chosen = problem.selection(outcome, node.quantities(), invocation, node.purchases()).withNearTerm(node.near());
        return PortfolioEvaluation.value(alternative, PortfolioEvaluation.assign(alternative, chosen), query.values());
    }

    private void consider(Node node) {
        var evaluated = evaluate(node, node.schedule());
        if (ProductionPortfolioChoice.compare(evaluated, best) <= 0) return;
        // Validate against the original frame. Replaying the committed agenda, not
        // the search frontier, proves every physical insertion with fresh calendars.
        validation = new Validation(node, evaluated);
    }

    /** Each validation action is a separately charged resumable step. A long
     * candidate cannot suppress already checked results or neighbouring requests. */
    private void validateStep() {
        var current = validation;
        var node = current.candidate;
        if (current.replay == null) {
            var budget = budget();
            try {
                current.replay = new BatchProductionSchedule(physical(node.purchases()), problem.arrivals, problem.reservations, budget, 0, true, traceAssignments);
            } catch (BatchProductionPlanning.Limit | ProductionPlanningIncomplete unavailable) {
                limited = true; validation = null;
            } finally { validationWork += insertionLimit - budget.remaining; }
            return;
        }
        if (current.cursor < node.history().size()) {
            var budget = budget();
            var action = node.history().get(current.cursor);
            try {
                var replay = new BatchProductionSchedule(current.replay, budget); replay.resetConflictHints();
                replay.mode = Mode.DEFAULT; replay.protect = action.protectedWork();
                if (!action.insert(replay)) throw new IllegalStateException("independent agenda replay changed feasibility");
                current.replay = replay;
                current.cursor++;
            } catch (BatchProductionPlanning.Limit unavailable) {
                limited = true; validation = null;
            } finally { validationWork += insertionLimit - budget.remaining; }
            return;
        }
        var evaluated = current.proposed;
        var checkedValue = evaluate(node, current.replay);
        if (ProductionPortfolioChoice.compare(evaluated, checkedValue) != 0
                || !evaluated.allocation().next().materialWitness().equals(checkedValue.allocation().next().materialWitness())
                || !evaluated.allocation().next().footprint().equals(checkedValue.allocation().next().footprint()))
            throw new IllegalStateException("clean agenda validation changed the programme");
        PortfolioWitnessAudit.check(physical(node.purchases()), problem.arrivals,
                checkedValue.allocation().next().materialWitness().orElseThrow(),
                checkedValue.allocation().next().footprint().orElseThrow());
        if (traceAssignments) {
            var proof = new Proof(List.copyOf(current.replay.workerSpans), List.copyOf(current.replay.toolSpans), List.copyOf(current.replay.haulSpans));
            if (!proof.equals(new Proof(node.schedule().workerSpans, node.schedule().toolSpans, node.schedule().haulSpans)))
                throw new IllegalStateException("clean agenda validation changed assignments");
            PortfolioWitnessAudit.checkAssignments(current.replay.basis, proof, checkedValue.allocation().next().footprint().orElseThrow());
            selectedProof = proof;
        }
        checked++;
        best = checkedValue;
        validation = null;
    }
}
