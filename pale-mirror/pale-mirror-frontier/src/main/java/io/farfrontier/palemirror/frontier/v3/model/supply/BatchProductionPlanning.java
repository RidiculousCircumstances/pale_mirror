package io.farfrontier.palemirror.frontier.v3.model.supply;

import static io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.*;
import static io.farfrontier.palemirror.frontier.v3.model.supply.ProductionMaterialWitness.*;

import java.util.*;

/**
 * Bounded, reversible batch advice. No solver, world access, claims or worker assignments. Trials
 * rebuild hypothetical choices only; accepted quantities and dates are hard inputs.
 */
final class BatchProductionPlanning {
    static final int WORK_LIMIT = 12000, VARIANTS = 4, MAX_EVENTS = 512;

    static final class Limit extends RuntimeException {
        Limit() {
            super(null, null, false, false);
        }
    }

    static final class Budget {
        int remaining;
        int repairsRemaining = VARIANTS;

        Budget(int limit) {
            if (limit < 0 || limit > WORK_LIMIT)
                throw new IllegalArgumentException("invalid batch work limit");
            remaining = limit;
        }

        void step() {
            if (remaining == 0 || Thread.currentThread().isInterrupted()) throw new Limit();
            remaining--;
        }

        void repair() {
            if (repairsRemaining == 0) throw new Limit();
            step();
            repairsRemaining--;
        }
    }

    record JointResult(
            ProductionPlanningResult outcome, Map<String, Long> quantities, String query) {}

    record Query(
            Basis basis,
            List<Goal> accepted,
            List<Goal> requests,
            List<Integer> priorities,
            Map<String, List<SupplyPlanner.Arrival>> arrivals,
            Map<String, Long> reservations,
            boolean required,
            List<ProductionMinimum> minima)
            implements ProductionPlanningContinuation.Query<JointResult> {
        Query(
                Basis basis,
                List<Goal> accepted,
                List<Goal> requests,
                List<Integer> priorities,
                Map<String, List<SupplyPlanner.Arrival>> arrivals,
                Map<String, Long> reservations,
                boolean required) {
            this(
                    basis,
                    accepted,
                    requests,
                    priorities,
                    arrivals,
                    reservations,
                    required,
                    List.of());
        }

        Query {
            minima = List.copyOf(minima);
            accepted = List.copyOf(accepted);
            requests = List.copyOf(requests);
            priorities = List.copyOf(priorities);
            arrivals = Map.copyOf(arrivals);
            reservations = Map.copyOf(reservations);
        }

        public String label() {
            return "batches:" + requests.stream().map(Goal::item).toList();
        }
    }

    static ProductionPlanningResult solve(
            Basis basis,
            List<Goal> accepted,
            Goal request,
            Map<String, List<SupplyPlanner.Arrival>> arrivals,
            Map<String, Long> reservations) {
        return run(new Query(
                        basis,
                        accepted,
                        List.of(request),
                        List.of(0),
                        arrivals,
                        reservations,
                        false))
                .outcome();
    }

    static JointResult solveAll(
            Basis basis,
            List<Goal> accepted,
            List<Request> requests,
            Map<String, List<SupplyPlanner.Arrival>> arrivals,
            Map<String, Long> reservations,
            Map<String, List<Carry>> carry,
            boolean required) {
        return run(
                new Query(
                        basis,
                        accepted,
                        requests.stream()
                                .map(
                                        r ->
                                                new Goal(
                                                        r.item(),
                                                        r.maximum(),
                                                        r.deadline(),
                                                        r.allowed(),
                                                        false,
                                                        carry.getOrDefault(r.item(), List.of())))
                                .toList(),
                        requests.stream().map(Request::priority).toList(),
                        arrivals,
                        reservations,
                        required));
    }

    static JointResult run(Query query) {
        return ProductionPlanningContinuation.evaluate(
                query,
                () ->
                        new ProductionPlanningContinuation.Calculation<JointResult>() {
                            JointResult result;

                            public boolean complete() {
                                return result != null;
                            }

                            public String nextPhase() {
                                return "BOUNDED_BATCHES";
                            }

                            public boolean advance() {
                                result = calculate(query);
                                return true;
                            }

                            public JointResult result() {
                                return Objects.requireNonNull(result);
                            }
                        });
    }

    private static JointResult calculate(Query q) {
        return calculate(q, WORK_LIMIT);
    }

    static JointResult calculate(Query query, int workLimit) {
        long evidence = ProductionPlanningContinuation.trialStarted(query, workLimit);
        try {
            var result = calculateCaptured(query, workLimit);
            ProductionPlanningContinuation.trialFinished(evidence, query, workLimit, result, "");
            return result;
        } catch (ProductionPlanningIncomplete failure) {
            ProductionPlanningContinuation.trialFinished(evidence, query, workLimit, null,
                    failure.reason() + ":" + failure.getMessage());
            throw failure;
        }
    }

    private static JointResult calculateCaptured(Query query, int workLimit) {
        var budget = new Budget(workLimit);
        BatchProductionSchedule best = null;
        Map<String, Long> bestQuantities = Map.of();
        boolean limited = false;
        String invocation = UUID.randomUUID().toString();
        for (int variant = 0; variant < VARIANTS; variant++) {
            try {
                var state =
                        new BatchProductionSchedule(
                                query.basis(),
                                query.arrivals(),
                                query.reservations(),
                                budget,
                                variant);
                var history = new ArrayList<RootCheckpoint>();
                boolean hardGoalsMet = true;
                for (var goal : query.accepted()) {
                    var accepted = tryRoot(state, history, goal, goal.quantity());
                    if (accepted == null) {
                        hardGoalsMet = false;
                        break;
                    }
                    history = remember(accepted, goal, goal.quantity());
                    state = accepted.state();
                }
                if (!hardGoalsMet || !minimumProduction(state, query)) continue;
                // Minima describe retained process work, not substitutable consumer roots.
                // Keep their entire schedule outside the reversible suffix.
                if (!query.minima().isEmpty()) history.clear();
                var quantities = new TreeMap<String, Long>();
                for (int index : requestOrder(query, variant)) {
                    var goal = query.requests().get(index);
                    long low = 0;
                    long high = goal.quantity();
                    var chosen = new RootAttempt(state, history, state);
                    try {
                        // Preserve a checked useful unit if a larger inquiry runs out of work.
                        if (high > 0) {
                            var unit = tryRoot(state, history, goal, 1);
                            if (unit != null) {
                                low = 1;
                                chosen = unit;
                            }
                        }
                        while (low < high) {
                            long middle = low + Math.ceilDiv(high - low, 2);
                            var trial = tryRoot(state, history, goal, middle);
                            if (trial == null) high = middle - 1;
                            else {
                                low = middle;
                                chosen = trial;
                            }
                        }
                    } catch (Limit exhausted) {
                        limited = true;
                    }
                    history = remember(chosen, goal, low);
                    state = chosen.state();
                    quantities.put(goal.item(), low);
                    if (limited) break;
                }
                int improvement = compare(quantities, bestQuantities, query);
                if (best == null
                        || improvement > 0
                        || improvement == 0 && state.cost() < best.cost()) {
                    best = state;
                    bestQuantities = Map.copyOf(quantities);
                }
                if (limited) break;
            } catch (Limit exhausted) {
                limited = true;
                break;
            } catch (ProductionPlanningIncomplete noWitness) {
                if (noWitness.reason() == ProductionPlanningIncomplete.Reason.WORK_LIMIT) {
                    limited = true;
                    break;
                }
            }
        }
        if (best == null)
            throw new ProductionPlanningIncomplete(
                    limited
                            ? ProductionPlanningIncomplete.Reason.WORK_LIMIT
                            : ProductionPlanningIncomplete.Reason.NO_WITNESS,
                    limited ? "BATCH_WORK_LIMIT_NO_WITNESS" : "NO_CHECKED_BATCH_PROGRAMME");
        boolean covered = true;
        for (var goal : query.requests())
            covered &= bestQuantities.getOrDefault(goal.item(), 0L) == goal.quantity();
        return new JointResult(
                best.result(
                        query.requests().getFirst(),
                        bestQuantities,
                        covered,
                        invocation,
                        limited,
                        workLimit - budget.remaining),
                bestQuantities,
                invocation);
    }

    private static List<Integer> requestOrder(Query query, int variant) {
        var order = new ArrayList<Integer>();
        for (int i = 0; i < query.requests().size(); i++) order.add(i);
        order.sort(
                Comparator.<Integer>comparingInt(i -> query.priorities().get(i))
                        .thenComparingLong(
                                i -> variant >= 2 ? query.requests().get(i).deadline() : i)
                        .thenComparingInt(i -> i));
        return order;
    }

    private static boolean minimumProduction(BatchProductionSchedule state, Query query) {
        for (var minimum : query.minima()) {
            long completed =
                    state.events.stream()
                            .mapToLong(
                                    e ->
                                            e.batches()
                                                    * minimum.processes()
                                                            .getOrDefault(e.process(), 0L))
                            .sum();
            for (var process :
                    query.basis().processes().stream()
                            .sorted(Comparator.comparing(SupplyPlanner.Process::id))
                            .toList()) {
                long coefficient = minimum.processes().getOrDefault(process.id(), 0L);
                if (coefficient == 0 || completed >= minimum.quantity()) continue;
                long count = Math.ceilDiv(minimum.quantity() - completed, coefficient);
                var trial = new BatchProductionSchedule(state);
                long deadline =
                        query.requests().stream()
                                .mapToLong(Goal::deadline)
                                .max()
                                .orElse(Long.MAX_VALUE);
                if (trial.produce(process, count, deadline, Set.of(process.product()))) {
                    state.copy(trial);
                    completed += count * coefficient;
                }
            }
            if (completed < minimum.quantity()) return false;
        }
        return true;
    }

    private record RootCheckpoint(Goal goal, long quantity, BatchProductionSchedule before) {}

    private record RootAttempt(
            BatchProductionSchedule state,
            List<RootCheckpoint> history,
            BatchProductionSchedule beforeRoot) {}

    private static ArrayList<RootCheckpoint> remember(
            RootAttempt attempt, Goal goal, long quantity) {
        var history = new ArrayList<>(attempt.history());
        if (quantity > 0) history.add(new RootCheckpoint(goal, quantity, attempt.beforeRoot()));
        while (history.size() > VARIANTS) history.removeFirst();
        return history;
    }

    private static RootAttempt tryRoot(
            BatchProductionSchedule state, List<RootCheckpoint> history, Goal goal, long quantity) {
        var trial = new BatchProductionSchedule(state);
        trial.blockedItems = new TreeSet<>();
        if (trial.root(goal, quantity)) return new RootAttempt(trial, history, state);
        // A failed draw is a conflict hint, not a proof of the cause or a capacity bound.
        // Only replace one hypothetical producer and replay the affected suffix. Earlier
        // quantities, dates, permissions, carry identities and physical basis stay fixed.
        var blocked = Set.copyOf(trial.blockedItems);
        for (int i = history.size() - 1; i >= 0; i--) {
            var checkpoint = history.get(i);
            int firstEvent = checkpoint.before().events.size();
            int lastEvent =
                    i + 1 < history.size()
                            ? history.get(i + 1).before().events.size()
                            : state.events.size();
            for (int eventIndex = firstEvent; eventIndex < lastEvent; eventIndex++) {
                var event = state.events.get(eventIndex);
                boolean consumesBlocked =
                        state.needs.stream()
                                .anyMatch(
                                        need ->
                                                need.event().equals(Optional.of(event.id()))
                                                        && blocked.contains(need.item()));
                if (!consumesBlocked) continue;
                for (var alternative :
                        state.basis.processes().stream()
                                .filter(
                                        p ->
                                                p.product().equals(event.product())
                                                        && !p.id().equals(event.process()))
                                .sorted(
                                        Comparator.comparingLong(
                                                        (SupplyPlanner.Process p) ->
                                                                p.completionTicks(1))
                                                .thenComparing(SupplyPlanner.Process::id))
                                .toList()) {
                    state.budget.repair();
                    var replay = new BatchProductionSchedule(checkpoint.before());
                    replay.preferredProducers.put(event.product(), alternative.id());
                    replay.blockedItems = new TreeSet<>();
                    var revised = new ArrayList<>(history.subList(0, i));
                    boolean retained = true;
                    for (int j = i; j < history.size(); j++) {
                        var prior = history.get(j);
                        var before = new BatchProductionSchedule(replay);
                        if (!replay.root(prior.goal(), prior.quantity())) {
                            retained = false;
                            break;
                        }
                        revised.add(new RootCheckpoint(prior.goal(), prior.quantity(), before));
                    }
                    if (!retained) continue;
                    var beforeRoot = new BatchProductionSchedule(replay);
                    if (replay.root(goal, quantity))
                        return new RootAttempt(replay, revised, beforeRoot);
                }
            }
        }
        return null;
    }

    private static int compare(Map<String, Long> a, Map<String, Long> b, Query q) {
        for (int priority : new TreeSet<>(q.priorities())) {
            long x = 0, y = 0;
            for (int i = 0; i < q.requests().size(); i++)
                if (q.priorities().get(i) == priority) {
                    x += a.getOrDefault(q.requests().get(i).item(), 0L);
                    y += b.getOrDefault(q.requests().get(i).item(), 0L);
                }
            if (x != y) return Long.compare(x, y);
        }
        return 0;
    }
}
