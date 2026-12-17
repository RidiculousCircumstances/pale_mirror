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

        Budget(int limit) {
            remaining = limit;
        }

        void step() {
            if (--remaining < 0 || Thread.currentThread().isInterrupted()) throw new Limit();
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

    static JointResult calculate(Query q, int workLimit) {
        var budget = new Budget(workLimit);
        BatchProductionSchedule best = null;
        Map<String, Long> bestQuantities = Map.of();
        boolean limited = false;
        String id = UUID.randomUUID().toString();
        for (int variant = 0; variant < VARIANTS; variant++) {
            try {
                var state =
                        new BatchProductionSchedule(
                                q.basis(), q.arrivals(), q.reservations(), budget, variant);
                boolean hard = true;
                for (var goal : q.accepted()) {
                    var trial = new BatchProductionSchedule(state);
                    if (!trial.root(goal, goal.quantity())) {
                        hard = false;
                        break;
                    }
                    state = trial;
                }
                if (!hard) continue;
                for (var minimum : q.minima()) {
                    long n =
                            state.events.stream()
                                    .mapToLong(
                                            e ->
                                                    e.batches()
                                                            * minimum.processes()
                                                                    .getOrDefault(e.process(), 0L))
                                    .sum();
                    for (var p :
                            q.basis().processes().stream()
                                    .sorted(Comparator.comparing(SupplyPlanner.Process::id))
                                    .toList()) {
                        long coefficient = minimum.processes().getOrDefault(p.id(), 0L);
                        if (coefficient == 0 || n >= minimum.quantity()) continue;
                        long count = Math.ceilDiv(minimum.quantity() - n, coefficient);
                        var trial = new BatchProductionSchedule(state);
                        long deadline =
                                q.requests().stream()
                                        .mapToLong(Goal::deadline)
                                        .max()
                                        .orElse(Long.MAX_VALUE);
                        if (trial.produce(p, count, deadline, Set.of(p.product()))) {
                            state = trial;
                            n += count * coefficient;
                        }
                    }
                    if (n < minimum.quantity()) {
                        hard = false;
                        break;
                    }
                }
                if (!hard) continue;
                var quantities = new TreeMap<String, Long>();
                var order = new ArrayList<Integer>();
                for (int i = 0; i < q.requests().size(); i++) order.add(i);
                final int v = variant;
                order.sort(
                        Comparator.<Integer>comparingInt(i -> q.priorities().get(i))
                                .thenComparingLong(i -> v >= 2 ? q.requests().get(i).deadline() : i)
                                .thenComparingInt(i -> i));
                for (int i : order) {
                    var goal = q.requests().get(i);
                    long low = 0, high = goal.quantity();
                    BatchProductionSchedule chosen = state;
                    // Try a useful unit first: a large failed inquiry cannot erase it.
                    try {
                        if (high > 0) {
                            var unit = new BatchProductionSchedule(state);
                            if (unit.root(goal, 1)) {
                                low = 1;
                                chosen = unit;
                            }
                        }
                        while (low < high) {
                            long middle = low + Math.ceilDiv(high - low, 2);
                            var trial = new BatchProductionSchedule(state);
                            if (trial.root(goal, middle)) {
                                low = middle;
                                chosen = trial;
                            } else high = middle - 1;
                        }
                    } catch (Limit stop) {
                        limited = true;
                    }
                    state = chosen;
                    quantities.put(goal.item(), low);
                    if (limited) break;
                }
                if (!hard) continue;
                if (best == null
                        || compare(quantities, bestQuantities, q) > 0
                        || compare(quantities, bestQuantities, q) == 0
                                && state.cost() < best.cost()) {
                    best = state;
                    bestQuantities = Map.copyOf(quantities);
                }
                if (limited) break;
            } catch (Limit stop) {
                limited = true;
                break;
            }
        }
        if (best == null)
            throw new ProductionPlanningIncomplete(
                    limited ? "BATCH_WORK_LIMIT_NO_WITNESS" : "NO_CHECKED_BATCH_PROGRAMME");
        boolean covered = !limited;
        for (var r : q.requests())
            covered &= bestQuantities.getOrDefault(r.item(), 0L) == r.quantity();
        return new JointResult(
                best.result(
                        q.requests().getFirst(),
                        bestQuantities,
                        covered,
                        id,
                        limited,
                        workLimit - budget.remaining),
                bestQuantities,
                id);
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
